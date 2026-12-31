package io.blocktics.monitoring.service;

import com.sun.management.OperatingSystemMXBean;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import jdk.management.VirtualThreadSchedulerMXBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/** Consumo de recursos del proceso y del servidor, con lo que ofrecen Java y {@code /proc}. */
@Component
public class ResourceReader {

    /** Uso de algo con límite; {@code max} 0 si no se conoce. */
    public record UsageDto(long used, long max) {
        public int percent() {
            return max <= 0 ? 0 : (int) Math.min(100, Math.round(used * 100.0 / max));
        }
    }

    public record DatabasePoolDto(int active, int idle, int max, int waiting) {}

    public record BlockedThreadDto(String name, String waitingFor, String heldBy, boolean deadlocked) {}

    /** {@code virtualRunning}/{@code virtualQueued}: hilos virtuales, que no aparecen entre los de plataforma. */
    public record ThreadsDto(int live, int peak, long runnable, long waiting, int virtualRunning, long virtualQueued,
                             List<BlockedThreadDto> blocked) {
        public boolean deadlock() {
            return blocked.stream().anyMatch(BlockedThreadDto::deadlocked);
        }
    }

    /**
     * @param appCpuPercent    parte de todos los procesadores que usa BlockTics
     * @param serverCpuPercent uso total del servidor; nulo si no se puede leer
     * @param processMemory    memoria real del proceso; nulo fuera de Linux
     * @param totalMemory      la del contenedor si tiene límite; si no, la del servidor
     * @param disk             el del servidor entero: Docker no da a cada contenedor uno propio
     * @param dataBytes        lo que ocupan la base y los archivos de BlockTics; nulo si no se conoce
     */
    public record ResourcesDto(Duration uptime, int processors, int appCpuPercent, Integer serverCpuPercent,
                               UsageDto heap, Long processMemory, UsageDto totalMemory, boolean memoryLimited,
                               UsageDto disk, Long dataBytes, DatabasePoolDto database) {}

    private static final long STALE_NANOS = Duration.ofSeconds(30).toNanos();

    private final ObjectProvider<DataSource> dataSource;
    private final DataSizeReader dataSize;
    private final OperatingSystemMXBean os = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
    private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();

    private long lastCpuNanos;
    private long lastSampleNanos;
    private double appCpu;
    private double serverCpu = -1;
    private long[] lastServerTicks = serverTicks();

    public ResourceReader(ObjectProvider<DataSource> dataSource, DataSizeReader dataSize) {
        this.dataSource = dataSource;
        this.dataSize = dataSize;
        this.lastCpuNanos = os.getProcessCpuTime();
        this.lastSampleNanos = System.nanoTime();
    }

    /** El uso de CPU se mide entre dos lecturas: tomarlas a ritmo fijo evita valores que dependan de quién mira. */
    @Scheduled(fixedRate = 10_000, initialDelay = 10_000)
    synchronized void sampleCpu() {
        long now = System.nanoTime();
        long cpu = os.getProcessCpuTime();
        double elapsed = (double) (now - lastSampleNanos) * os.getAvailableProcessors();
        if (elapsed > 0) appCpu = Math.clamp((cpu - lastCpuNanos) / elapsed, 0, 1);
        serverCpu = serverCpu();
        lastCpuNanos = cpu;
        lastSampleNanos = now;
    }

    public synchronized ResourcesDto resources() {
        if (System.nanoTime() - lastSampleNanos > STALE_NANOS) sampleCpu();   // tareas programadas apagadas
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        File root = new File("").getAbsoluteFile();
        return new ResourcesDto(
            Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime()),
            os.getAvailableProcessors(),
            (int) Math.round(appCpu * 100),
            serverCpu < 0 ? null : (int) Math.round(serverCpu * 100),
            new UsageDto(heap.getUsed(), Math.max(heap.getMax(), 0)),
            procBytes("/proc/self/status", "VmRSS:"),
            totalMemory(),
            memoryLimited(),
            new UsageDto(root.getTotalSpace() - root.getUsableSpace(), root.getTotalSpace()),
            dataSize.bytes(),
            databasePool());
    }

    public ThreadsDto threads() {
        long[] deadlockedIds = threads.findDeadlockedThreads();
        Set<Long> deadlocked = deadlockedIds == null ? Set.of()
            : LongStream.of(deadlockedIds).boxed().collect(Collectors.toSet());
        List<ThreadInfo> infos = Arrays.stream(threads.getThreadInfo(threads.getAllThreadIds()))
            .filter(Objects::nonNull).toList();
        List<BlockedThreadDto> blocked = new ArrayList<>();
        for (ThreadInfo info : infos) {
            boolean dead = deadlocked.contains(info.getThreadId());
            if (dead || info.getThreadState() == Thread.State.BLOCKED) {
                String lock = info.getLockInfo() == null ? "—" : ErrorTypes.shortName(info.getLockInfo().getClassName());
                blocked.add(new BlockedThreadDto(info.getThreadName(), lock,
                    info.getLockOwnerName() == null ? "—" : info.getLockOwnerName(), dead));
            }
        }
        long runnable = infos.stream().filter(i -> i.getThreadState() == Thread.State.RUNNABLE).count();
        VirtualThreadSchedulerMXBean virtual = ManagementFactory.getPlatformMXBean(VirtualThreadSchedulerMXBean.class);
        return new ThreadsDto(infos.size(), threads.getPeakThreadCount(), runnable,
            infos.size() - runnable - blocked.size(),
            virtual == null ? 0 : Math.max(virtual.getMountedVirtualThreadCount(), 0),
            virtual == null ? 0 : Math.max(virtual.getQueuedVirtualThreadCount(), 0),
            blocked);
    }

    /** Dentro de un contenedor con límite, Java da el uso del contenedor; {@code /proc/stat} es siempre el servidor. */
    private double serverCpu() {
        long[] ticks = serverTicks();
        if (ticks == null || lastServerTicks == null) return os.getCpuLoad();
        long total = ticks[0] - lastServerTicks[0];
        long idle = ticks[1] - lastServerTicks[1];
        lastServerTicks = ticks;
        return total <= 0 ? serverCpu : Math.clamp(1 - (double) idle / total, 0, 1);
    }

    /** Tiempo total y en reposo desde que encendió el servidor; nulo fuera de Linux. */
    private static long[] serverTicks() {
        try (Stream<String> lines = Files.lines(Path.of("/proc/stat"))) {
            // cpu user nice system idle iowait irq softirq steal (lo que sigue ya está contado en user y nice)
            long[] t = Arrays.stream(lines.findFirst().orElseThrow().trim().split("\\s+"))
                .skip(1).limit(8).mapToLong(Long::parseLong).toArray();
            return new long[] {LongStream.of(t).sum(), t[3] + t[4]};
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private boolean memoryLimited() {
        Long total = procBytes("/proc/meminfo", "MemTotal:");
        return total != null && os.getTotalMemorySize() < total;
    }

    /** Linux cuenta como ocupada la memoria que usa de caché: «disponible» es la que de verdad queda. */
    private UsageDto totalMemory() {
        Long total = procBytes("/proc/meminfo", "MemTotal:");
        Long available = procBytes("/proc/meminfo", "MemAvailable:");
        if (total == null || available == null || memoryLimited()) {
            // Fuera de Linux, o en un contenedor con su propio límite de memoria
            total = os.getTotalMemorySize();
            available = os.getFreeMemorySize();
        }
        return new UsageDto(total - available, total);
    }

    private static Long procBytes(String file, String key) {
        try {
            return Files.readAllLines(Path.of(file)).stream()
                .filter(line -> line.startsWith(key))
                .map(line -> Long.parseLong(line.substring(key.length()).replace("kB", "").trim()) * 1024)
                .findFirst().orElse(null);
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    private DatabasePoolDto databasePool() {
        try {
            DataSource source = dataSource.getIfAvailable();
            if (source == null || !source.isWrapperFor(HikariDataSource.class)) return null;
            HikariDataSource hikari = source.unwrap(HikariDataSource.class);
            HikariPoolMXBean pool = hikari.getHikariPoolMXBean();
            return pool == null ? null : new DatabasePoolDto(pool.getActiveConnections(), pool.getIdleConnections(),
                hikari.getMaximumPoolSize(), pool.getThreadsAwaitingConnection());
        } catch (SQLException e) {
            return null;
        }
    }
}
