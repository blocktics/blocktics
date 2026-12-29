package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.security.DynamicPermissionRegistrar;
import io.blocktics.platform.security.DynamicRouteRegistry;
import io.blocktics.platform.widget.DynamicWidgetRegistry;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.pf4j.PluginDescriptor;
import org.pf4j.PluginManager;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Los permisos y las transacciones de un módulo valen igual que los del núcleo. */
class PluginInfrastructureTest {

    @TempDir
    Path tempDir;

    private final Set<String> granted = new java.util.HashSet<>();
    private final GenericApplicationContext root = new GenericApplicationContext();
    private final RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
    private final PluginManager pf4j = mock(PluginManager.class);
    private final RecordingTransactions transactions = new RecordingTransactions();
    private Pf4jPluginRuntime runtime;

    @BeforeEach
    void setUp() {
        root.registerBean("access", Access.class, () -> new Access(granted));
        root.registerBean("transactionManager", PlatformTransactionManager.class, () -> transactions);
        root.refresh();
        mapping.setApplicationContext(root);
        mapping.afterPropertiesSet();
        AppRegistry apps = new AppRegistry(List.of());
        runtime = new Pf4jPluginRuntime(root, apps, new DynamicSpringPluginBridge(apps, providerOf(mapping),
            providerOf(mock(DynamicWidgetRegistry.class)), providerOf(mock(DynamicRouteRegistry.class)),
            providerOf(mock(DynamicPermissionRegistrar.class))), "1.0.0", pf4j);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("visor", "", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        runtime.shutdown();
        root.close();
    }

    @Test
    void rechazaLaAccionSinPermiso() throws Throwable {
        load("demo-rest", "rest", ControllerConfig.class);
        assertThrows(AccessDeniedException.class, () -> call("/demo/guarded"));
    }

    @Test
    void permiteLaAccionConPermiso() throws Throwable {
        load("demo-rest", "rest", ControllerConfig.class);
        granted.add("demo:write");
        assertEquals("ok", call("/demo/guarded"));
    }

    @Test
    void noTocaLasAccionesSinAnotacion() throws Throwable {
        load("demo-rest", "rest", ControllerConfig.class);
        assertEquals("open", call("/demo/open"));
    }

    @Test
    void admiteUnModuloQueYaActivabaLaSeguridad() throws Throwable {
        load("demo-rest", "rest", SelfSecuredConfig.class);
        assertThrows(AccessDeniedException.class, () -> call("/demo/guarded"));
        granted.add("demo:write");
        assertEquals("ok", call("/demo/guarded"));
    }

    @Test
    void unServicioConPermisosSigueDisponibleParaSusModulosHermanos() throws Throwable {
        load("demo-service", "service", ServiceConfig.class);
        load("demo-client", "rest", ClientConfig.class);
        assertThrows(AccessDeniedException.class, () -> call("/demo/client"));
        granted.add("demo:write");
        assertEquals("servicio", call("/demo/client"));
    }

    @Test
    void confirmaLaTransaccionSiTodoSaleBien() throws Throwable {
        load("demo-tx", "service", TransactionalConfig.class);
        assertEquals(true, call("/demo/tx/ok"));
        assertEquals(List.of("begin", "commit"), transactions.log);
    }

    @Test
    void deshaceLaTransaccionSiAlgoFallaALaMitad() throws Throwable {
        load("demo-tx", "service", TransactionalConfig.class);
        assertThrows(IllegalStateException.class, () -> call("/demo/tx/fail"));
        assertEquals(List.of("begin", "rollback"), transactions.log);
    }

    // ── Módulos de ejemplo ──

    public static class TransactionalService {
        @Transactional
        public boolean run(boolean fail) {
            if (fail) throw new IllegalStateException("falla a la mitad");
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
    }

    @RestController
    public static class TransactionalController {
        private final TransactionalService service;

        public TransactionalController(TransactionalService service) {
            this.service = service;
        }

        @GetMapping("/demo/tx/ok")
        public boolean ok() {
            return service.run(false);
        }

        @GetMapping("/demo/tx/fail")
        public boolean fail() {
            return service.run(true);
        }
    }

    @Configuration
    public static class TransactionalConfig {
        @Bean
        public TransactionalService transactionalService() {
            return new TransactionalService();
        }

        @Bean
        public TransactionalController transactionalController(TransactionalService service) {
            return new TransactionalController(service);
        }
    }

    private static final class RecordingTransactions extends AbstractPlatformTransactionManager {
        private final List<String> log = new java.util.ArrayList<>();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            log.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            log.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            log.add("rollback");
        }
    }

    public record Access(Set<String> granted) {
        public boolean can(String permission) {
            return granted.contains(permission);
        }
    }

    /** Implementa una interfaz: con proxies de interfaz perdería sus rutas. */
    @RestController
    public static class GuardedController implements Supplier<String> {
        private final String answer;

        public GuardedController(String answer) {
            this.answer = answer;
        }

        @GetMapping("/demo/guarded")
        @PreAuthorize("@access.can('demo:write')")
        public String guarded() {
            return answer;
        }

        @GetMapping("/demo/open")
        public String open() {
            return "open";
        }

        @Override
        public String get() {
            return answer;
        }
    }

    @Configuration
    public static class ControllerConfig {
        @Bean
        public GuardedController guardedController() {
            return new GuardedController("ok");
        }
    }

    @Configuration
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
    public static class SelfSecuredConfig {
        @Bean
        public GuardedController guardedController() {
            return new GuardedController("ok");
        }
    }

    public interface DemoService {
        String run();
    }

    public static class GuardedService implements DemoService {
        @Override
        @PreAuthorize("@access.can('demo:write')")
        public String run() {
            return "servicio";
        }
    }

    @Configuration
    public static class ServiceConfig {
        @Bean
        public DemoService demoService() {
            return new GuardedService();
        }
    }

    @RestController
    public static class ClientController {
        private final DemoService service;

        public ClientController(DemoService service) {
            this.service = service;
        }

        @GetMapping("/demo/client")
        public String client() {
            return service.run();
        }
    }

    @Configuration
    public static class ClientConfig {
        @Bean
        public ClientController clientController(DemoService service) {
            return new ClientController(service);
        }
    }

    // ── Apoyo ──

    /** Llama al método igual que Spring MVC: por reflexión sobre el bean registrado. */
    private Object call(String path) throws Throwable {
        HandlerMethod handler = mapping.getHandlerMethods().entrySet().stream()
            .filter(e -> e.getKey().toString().contains(path))
            .findFirst().orElseThrow().getValue();
        try {
            return handler.getMethod().invoke(handler.getBean());
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void load(String id, String type, Class<?> config) throws Exception {
        Path jar = tempDir.resolve(id + ".jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Plugin-Id", id);
        manifest.getMainAttributes().putValue("Plugin-Version", "1.0.0");
        manifest.getMainAttributes().putValue(PluginBuildCompatibility.SPRING_BOOT_VERSION_ATTRIBUTE,
            org.springframework.boot.SpringBootVersion.getVersion());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new JarEntry("META-INF/blocktics/plugin.json"));
            out.write("""
                {"id":"%s","name":"Demo","version":"1.0.0","coreVersionRange":">=1.0.0","category":"demo",
                 "moduleType":"%s","configClass":"%s"}
                """.formatted(id, type, config.getName()).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        PluginDescriptor descriptor = mock(PluginDescriptor.class);
        when(descriptor.getVersion()).thenReturn("1.0.0");
        PluginWrapper wrapper = mock(PluginWrapper.class);
        when(wrapper.getDescriptor()).thenReturn(descriptor);
        when(wrapper.getPluginClassLoader()).thenReturn(getClass().getClassLoader());
        when(pf4j.loadPlugin(jar)).thenReturn(id);
        when(pf4j.startPlugin(id)).thenReturn(PluginState.STARTED);
        when(pf4j.getPlugin(id)).thenReturn(wrapper);
        runtime.loadModule(jar, false);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> providerOf(T instance) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(instance);
        return provider;
    }
}
