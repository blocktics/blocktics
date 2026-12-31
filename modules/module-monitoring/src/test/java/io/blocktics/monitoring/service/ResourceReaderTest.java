package io.blocktics.monitoring.service;

import io.blocktics.monitoring.service.ResourceReader.ResourcesDto;
import io.blocktics.monitoring.service.ResourceReader.UsageDto;
import io.blocktics.platform.storage.MediaStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import javax.sql.DataSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ResourceReaderTest {

    private final ResourceReader reader =
        new ResourceReader(new StaticListableBeanFactory().getBeanProvider(DataSource.class), sizes());

    private static DataSizeReader sizes() {
        StaticListableBeanFactory empty = new StaticListableBeanFactory();
        return new DataSizeReader(empty.getBeanProvider(DataSource.class), empty.getBeanProvider(MediaStorage.class));
    }

    @Test
    void readsRealValuesWithoutADatabase() {
        reader.sampleCpu();
        ResourcesDto resources = reader.resources();
        assertThat(resources.uptime()).isPositive();
        assertThat(resources.processors()).isPositive();
        assertThat(resources.appCpuPercent()).isBetween(0, 100);
        assertThat(resources.heap().used()).isPositive();
        assertThat(resources.totalMemory().percent()).isBetween(1, 100);
        assertThat(resources.disk().max()).isPositive();
        assertThat(resources.database()).isNull();
    }

    @Test
    void unknownDataSizeIsNotShownAsZero() {
        DataSizeReader sizes = sizes();
        sizes.measure();
        assertThat(sizes.bytes()).isNull();
    }

    @Test
    void usageWithoutALimitIsZeroPercent() {
        assertThat(new UsageDto(10, 0).percent()).isZero();
        assertThat(new UsageDto(899, 1000).percent()).isEqualTo(90);
    }

    /** Un hilo que espera un candado aparece con quien lo tiene. */
    @Test
    void listsABlockedThreadAndItsOwner() throws Exception {
        Object lock = new Object();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread owner = Thread.ofPlatform().name("duenio").start(() -> {
            synchronized (lock) {
                held.countDown();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        held.await();
        Thread waiter = Thread.ofPlatform().name("espera").start(() -> {
            synchronized (lock) {
                lock.notifyAll();
            }
        });
        try {
            for (int i = 0; i < 500 && waiter.getState() != Thread.State.BLOCKED; i++) Thread.sleep(10);
            assertThat(reader.threads().blocked()).anySatisfy(t -> {
                assertThat(t.name()).isEqualTo("espera");
                assertThat(t.heldBy()).isEqualTo("duenio");
                assertThat(t.deadlocked()).isFalse();
            });
            assertThat(reader.threads().deadlock()).isFalse();
        } finally {
            release.countDown();
            owner.join();
            waiter.join();
        }
    }
}
