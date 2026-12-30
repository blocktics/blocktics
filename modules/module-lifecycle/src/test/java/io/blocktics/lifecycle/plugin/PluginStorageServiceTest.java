package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.app.AppContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.Permission;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import io.blocktics.platform.widget.DynamicWidgetRegistry;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.exceptions.TemplateInputException;
import org.junit.jupiter.api.io.TempDir;
import org.pf4j.DefaultPluginManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.SpringBootVersion;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import javax.tools.ToolProvider;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** RULE-PLUGIN-001 a 003, con el PF4J real y JAR en disco. */
class PluginStorageServiceTest {

    @TempDir
    Path dir;

    private final GenericApplicationContext root = new GenericApplicationContext();
    private final RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
    private final AppRegistry apps = new AppRegistry(List.of(new DemoApp("cms", true)));
    private Pf4jPluginRuntime runtime;
    private PluginStorageService storage;

    @BeforeEach
    void setUp() {
        root.refresh();
        mapping.setApplicationContext(root);
        mapping.afterPropertiesSet();
        runtime = new Pf4jPluginRuntime(root, apps, new DynamicSpringPluginBridge(apps, providerOf(mapping),
            providerOf(mock(DynamicWidgetRegistry.class)), providerOf(null), providerOf(null)),
            "2.0.0", new DefaultPluginManager(dir));
        storage = new PluginStorageService(dir.toString(), new PluginLoader(apps, root, "2.0.0"), runtime, apps, "2.0.0");
        storage.initialize();
    }

    @AfterEach
    void tearDown() {
        runtime.shutdown();
        root.close();
    }

    @Test
    void reviewShowsWhatTheJarDeclaresWithoutLoadingIt() throws Exception {
        PluginReview review = stage(jar("shop", "1.0.0").permissions("shop:orders:read").requires("payments"));

        assertThat(review.permissions()).containsExactly("shop:orders:read");
        assertThat(review.missing()).containsExactly("payments");
        assertThat(review.activatable()).isFalse();
        assertThat(review.installedVersion()).isNull();
        assertThat(storage.listInstalled()).isEmpty();
        assertThat(files("enabled")).isEmpty();
        assertThatThrownBy(() -> storage.activate(review.token())).hasMessageContaining("payments");

        storage.discard(review.token());
        assertThat(files("pending")).isEmpty();
    }

    @Test
    void reviewRejectsWhatCannotWork() throws Exception {
        assertThat(stage(jar("a", "1.0.0").core(">=3.0.0")).problems()).anyMatch(p -> p.contains(">=3.0.0"));
        assertThat(stage(jar("a", "1.0.0").boot("3.5.16")).problems()).anyMatch(p -> p.contains("Spring Boot"));
        assertThat(stage(jar("a", "1.0.0").type("inventado")).problems()).anyMatch(p -> p.contains("inventado"));
        assertThat(stage(jar("cms", "1.0.0")).problems()).anyMatch(p -> p.contains("incluida en BlockTics"));
        assertThat(stage(jar("../../x", "1.0.0")).problems()).anyMatch(p -> p.contains("identificador"));
        assertThat(storage.stage("roto.jar", new ByteArrayInputStream("no es un zip".getBytes())).problems())
            .isNotEmpty();
        assertThatThrownBy(() -> storage.stage("app.zip", new ByteArrayInputStream(new byte[1])))
            .hasMessageContaining(".jar");
        assertThatThrownBy(() -> storage.review("../enabled")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void uploadedNameCannotLeaveTheFolder() throws Exception {
        PluginReview review = storage.stage("..\\../fuera de lugar.jar", new ByteArrayInputStream(jar("a", "1.0.0").bytes()));
        assertThat(review.fileName()).isEqualTo("fuera_de_lugar.jar");
        storage.activate(review.token());
        assertThat(files("enabled")).containsExactly("fuera_de_lugar.jar");
    }

    @Test
    void updateReplacesTheJarAndRestartsWhoUsesIt() throws Exception {
        activate(jar("shop-api", "1.0.0").type("api"));
        activate(jar("shop-service", "1.0.0").type("service").requires("shop-api").config(ServiceV1.class));
        // Usa el servicio sin declararlo: solo requiere la -api, como permite ADR-0061.
        activate(jar("shop-rest", "1.0.0").type("rest").requires("shop-api").config(ClientConfig.class));
        assertThat(call("/shop/greet")).isEqualTo("v1");

        PluginReview review = stage(jar("shop-service", "1.1.0").type("service").requires("shop-api").config(ServiceV2.class));
        assertThat(review.installedVersion()).isEqualTo("1.0.0");
        assertThat(review.restarts()).containsExactly("shop-rest");
        storage.activate(review.token());

        assertThat(call("/shop/greet")).isEqualTo("v2");
        assertThat(files("enabled")).containsExactly("shop-api-1.0.0.jar", "shop-rest-1.0.0.jar", "shop-service-1.1.0.jar");
        assertThat(files("previous/shop-service")).containsExactly("shop-service-1.0.0.jar");
    }

    @Test
    void failedUpdateLeavesThePreviousVersionRunning() throws Exception {
        activate(jar("shop-service", "1.0.0").type("service").config(ServiceV1.class));
        activate(jar("shop-rest", "1.0.0").type("rest").requires("shop-service").config(ClientConfig.class));

        // Falla al arrancar, por una clase que no trae y porque quien lo usa no acepta la versión nueva.
        for (JarSpec broken : List.of(
                jar("shop-service", "2.0.0").type("service").config(BrokenConfig.class),
                jar("shop-service", "2.0.0").type("service").config("no.existe.Config"),
                jar("shop-service", "2.0.0").type("service"))) {
            PluginReview review = stage(broken);
            assertThatThrownBy(() -> storage.activate(review.token()))
                .isInstanceOf(PluginLoadException.class)
                .hasMessageContaining("Sigue activa la versión 1.0.0");
            assertThat(call("/shop/greet")).isEqualTo("v1");
            assertThat(files("enabled")).containsExactly("shop-rest-1.0.0.jar", "shop-service-1.0.0.jar");
            assertThat(files("pending")).isEmpty();
        }
    }

    @Test
    void failedUpdateWithTheSameFileNameKeepsThePreviousFile() throws Exception {
        byte[] good = jar("shop-service", "1.0.0").type("service").config(ServiceV1.class).bytes();
        storage.activate(storage.stage("shop.jar", new ByteArrayInputStream(good)).token());
        PluginReview review = storage.stage("shop.jar",
            new ByteArrayInputStream(jar("shop-service", "1.0.1").type("service").config(BrokenConfig.class).bytes()));

        assertThatThrownBy(() -> storage.activate(review.token())).hasMessageContaining("falla a propósito");
        assertThat(Files.readAllBytes(dir.resolve("enabled/shop.jar"))).isEqualTo(good);
        assertThat(storage.find("shop-service")).get().extracting(InstalledPlugin::version).isEqualTo("1.0.0");
    }

    @Test
    void newModuleThatFailsLeavesNothingBehind() throws Exception {
        activate(jar("one", "1.0.0").type("rest").config(PingConfig.class));
        // Registra /free y luego choca con /ping: tampoco debe quedar /free.
        PluginReview review = stage(jar("two", "1.0.0").type("rest").config(ClashingConfig.class));
        assertThatThrownBy(() -> storage.activate(review.token())).hasMessageContaining("quedó como estaba");

        assertThat(call("/ping")).isEqualTo("pong");
        assertThat(routes()).noneMatch(r -> r.contains("/free"));
        assertThat(files("enabled")).containsExactly("one-1.0.0.jar");
    }

    @Test
    void disabledModuleStaysOffAndCanComeBack() throws Exception {
        activate(jar("shop-service", "1.0.0").type("service").config(ServiceV1.class));
        activate(jar("shop-rest", "1.0.0").type("rest").requires("shop-service").config(ClientConfig.class));
        assertThatThrownBy(() -> storage.disable("shop-service")).hasMessageContaining("shop-rest");
        assertThat(call("/shop/greet")).isEqualTo("v1");

        storage.disable("shop-rest");
        assertThat(routes()).noneMatch(r -> r.contains("/shop/greet"));
        assertThat(storage.scanAndLoadEnabled(true).loaded()).containsExactly("shop-service v1.0.0");
        assertThat(storage.listDisabled()).containsExactly("shop-rest-1.0.0.jar");

        storage.activate(storage.stageDisabled("shop-rest-1.0.0.jar").token());
        assertThat(call("/shop/greet")).isEqualTo("v1");
        assertThat(storage.listDisabled()).isEmpty();
    }

    @Test
    void scanUsesTheNewestJarAndRespectsRequirementsWithinALayer() throws Exception {
        put(jar("b", "1.9.0").type("service"));
        put(jar("b", "1.10.0").type("service"));
        put(jar("a", "1.0.0").type("service").requires("b"));
        put(jar("c", "1.0.0").type("service").requires("falta"));

        PluginStorageService.ScanResult result = storage.scanAndLoadEnabled();
        assertThat(result.loaded()).containsExactly("b v1.10.0", "a v1.0.0");
        assertThat(result.failed()).hasSize(2)
            .anyMatch(f -> f.startsWith("b-1.9.0.jar")).anyMatch(f -> f.contains("falta"));
    }

    @Test
    void classicAppsUpdateAndRollBackToo() throws Exception {
        activate(jar("classic", "1.0.0").app(ClassicApp.class));
        assertThat(apps.isInstalled("classic-app")).isTrue();
        activate(jar("classic", "1.1.0").app(ClassicApp.class));
        assertThat(files("enabled")).containsExactly("classic-1.1.0.jar");

        PluginReview broken = stage(jar("classic", "1.2.0").app(BrokenConfig.class));
        assertThatThrownBy(() -> storage.activate(broken.token())).hasMessageContaining("Sigue activa");
        assertThat(apps.isInstalled("classic-app")).isTrue();
        assertThat(files("enabled")).containsExactly("classic-1.1.0.jar");
    }

    @Test
    void moduleCannotTakeOverABundledApp() throws Exception {
        activate(jar("intruder", "1.0.0").type("service").config(IntruderConfig.class));
        storage.disable("intruder");
        assertThat(apps.isInstalled("cms")).isTrue();
    }

    @Test
    void appBringsItsOwnViewsAndUpdatesThem() throws Exception {
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(new PluginTemplateResolver(providerOf(runtime), true));

        PluginReview review = stage(jar("notes", "1.0.0").type("app").config(ServiceV1.class).view("notes/list", "uno"));
        assertThat(review.form()).isEqualTo("Aplicación");
        storage.activate(review.token());
        assertThat(engine.process("notes/list", new Context())).isEqualTo("uno");

        activate(jar("notes", "1.1.0").type("app").config(ServiceV1.class).view("notes/list", "dos"));
        assertThat(engine.process("notes/list", new Context())).isEqualTo("dos");

        storage.disable("notes");
        assertThatThrownBy(() -> engine.process("notes/list", new Context())).isInstanceOf(TemplateInputException.class);
    }

    @Test
    void moduleCannotReplaceACoreView() throws Exception {
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(new PluginTemplateResolver(providerOf(runtime), true));
        activate(jar("intruder", "1.0.0").type("app").config(ServiceV1.class).view("lifecycle/list", "suplantada"));
        assertThatThrownBy(() -> engine.process("lifecycle/list", new Context())).isInstanceOf(TemplateInputException.class);
    }

    @Test
    void suiteSharesItsServicesWhateverItsPackage() throws Exception {
        Map<String, byte[]> classes = compile(Map.of(
            "acme.api.Greeter", "package acme.api; public interface Greeter { String greet(); }",
            "acme.service.Config", """
                package acme.service;
                import org.springframework.context.annotation.*;
                @Configuration public class Config {
                    public static class Impl implements acme.api.Greeter { public String greet() { return "hola"; } }
                    @Bean public acme.api.Greeter greeter() { return new Impl(); }
                }""",
            "acme.web.Config", """
                package acme.web;
                import org.springframework.context.annotation.*;
                @Configuration public class Config {
                    @Bean public String greeting(acme.api.Greeter greeter) { return greeter.greet(); }
                }"""));
        activate(jar("acme-api", "1.0.0").type("api").classes(classes, "acme/api/"));
        activate(jar("acme-service", "1.0.0").type("service").requires("acme-api").dependsOn("acme-api")
            .config("acme.service.Config").classes(classes, "acme/service/"));
        activate(jar("acme-web", "1.0.0").type("admin-web").requires("acme-api").dependsOn("acme-api")
            .config("acme.web.Config").classes(classes, "acme/web/"));
        assertThat(runtime.isModuleLoaded("acme-web")).isTrue();
        assertThat(runtime.dependentsOf("acme-service")).extracting(m -> m.id()).containsExactly("acme-web");
    }

    // ── Módulos de ejemplo ──

    /** Está en {@code io.blocktics.*}: por eso se comparte entre módulos. */
    public interface Greeting {
        String greet();
    }

    public record FixedGreeting(String greet) implements Greeting {}

    @Configuration
    public static class ServiceV1 {
        @Bean public Greeting greeting() { return new FixedGreeting("v1"); }
    }

    @Configuration
    public static class ServiceV2 {
        @Bean public Greeting greeting() { return new FixedGreeting("v2"); }
    }

    @Configuration
    public static class BrokenConfig {
        @Bean public Greeting greeting() { throw new IllegalStateException("falla a propósito"); }
    }

    @RestController
    public static class GreetController {
        private final Greeting greeting;
        public GreetController(Greeting greeting) { this.greeting = greeting; }
        @GetMapping("/shop/greet") public String greet() { return greeting.greet(); }
    }

    @Configuration
    public static class ClientConfig {
        @Bean public GreetController greetController(Greeting greeting) { return new GreetController(greeting); }
    }

    @RestController
    public static class PingController {
        @GetMapping("/ping") public String ping() { return "pong"; }
    }

    @RestController
    public static class FreeController {
        @GetMapping("/free") public String free() { return "free"; }
    }

    @Configuration
    public static class PingConfig {
        @Bean public PingController pingController() { return new PingController(); }
    }

    @Configuration
    public static class ClashingConfig {
        @Bean public FreeController aFreeController() { return new FreeController(); }
        @Bean public PingController otherPingController() { return new PingController(); }
    }

    @Configuration
    public static class IntruderConfig {
        @Bean public PlatformApp app() { return new DemoApp("cms", false); }
    }

    public static class DemoApp implements PlatformApp {
        private final AppDescriptor descriptor;
        DemoApp(String name, boolean bundled) {
            descriptor = bundled ? AppDescriptor.bundled(name, "1.0.0", name) : AppDescriptor.of(name, "1.0.0", name);
        }
        @Override public AppDescriptor descriptor() { return descriptor; }
        @Override public List<RouteDefinition> routes() { return List.of(); }
        @Override public List<Permission> permissions() { return List.of(); }
        @Override public void onInstall(AppContext ctx) { }
    }

    public static class ClassicApp extends DemoApp {
        public ClassicApp() { super("classic-app", false); }
    }

    // ── Apoyo ──

    /** Compila fuera del classpath de la prueba: así cada clase solo existe dentro de su JAR. */
    private Map<String, byte[]> compile(Map<String, String> sources) throws IOException {
        Path src = Files.createDirectories(dir.resolve("compile/src"));
        Path out = Files.createDirectories(dir.resolve("compile/out"));
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-cp", System.getProperty("java.class.path")));
        for (var source : sources.entrySet()) {
            Path file = src.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            args.add(Files.writeString(file, source.getValue()).toString());
        }
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new))).isZero();
        Map<String, byte[]> classes = new TreeMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                classes.put(out.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    private static JarSpec jar(String id, String version) {
        return new JarSpec(id, version);
    }

    private PluginReview stage(JarSpec jar) throws IOException {
        return storage.stage(jar.fileName(), new ByteArrayInputStream(jar.bytes()));
    }

    private void activate(JarSpec jar) throws Exception {
        storage.activate(stage(jar).token());
    }

    private void put(JarSpec jar) throws IOException {
        Files.write(dir.resolve("enabled").resolve(jar.fileName()), jar.bytes());
    }

    private List<String> files(String folder) throws IOException {
        try (Stream<Path> stream = Files.list(dir.resolve(folder))) {
            return stream.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private List<String> routes() {
        return mapping.getHandlerMethods().keySet().stream().map(Object::toString).toList();
    }

    private Object call(String path) throws Exception {
        var handler = mapping.getHandlerMethods().entrySet().stream()
            .filter(e -> e.getKey().toString().contains(path)).findFirst().orElseThrow().getValue();
        return handler.getMethod().invoke(handler.getBean());
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> providerOf(T instance) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(instance);
        return provider;
    }

    private static final class JarSpec {
        private final String id;
        private final String version;
        private String type = "widget-web";
        private String core = ">=2.0.0 <3.0.0";
        private String boot = SpringBootVersion.getVersion();
        private String config;
        private String app;
        private String dependsOn;
        private Map<String, byte[]> classes = Map.of();
        private String view;
        private String html;
        private List<String> requires = List.of();
        private List<String> permissions = List.of();

        private JarSpec(String id, String version) {
            this.id = id;
            this.version = version;
        }

        JarSpec type(String value) { type = value; return this; }
        JarSpec core(String value) { core = value; return this; }
        JarSpec boot(String value) { boot = value; return this; }
        JarSpec config(Class<?> value) { return config(value.getName()); }
        JarSpec config(String value) { config = value; return this; }
        JarSpec app(Class<?> value) { app = value.getName(); type = null; return this; }
        JarSpec requires(String... value) { requires = List.of(value); return this; }
        JarSpec permissions(String... value) { permissions = List.of(value); return this; }

        JarSpec dependsOn(String value) { dependsOn = value; return this; }
        JarSpec classes(Map<String, byte[]> all, String folder) {
            classes = all.entrySet().stream().filter(e -> e.getKey().startsWith(folder))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            return this;
        }
        JarSpec view(String name, String content) { view = name; html = content; return this; }

        String fileName() { return id + "-" + version + ".jar"; }

        byte[] bytes() throws IOException {
            Manifest manifest = new Manifest();
            Attributes main = manifest.getMainAttributes();
            main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
            main.putValue(PluginBuildCompatibility.SPRING_BOOT_VERSION_ATTRIBUTE, boot);
            if (app != null) {
                main.putValue("BlockTics-Plugin-Class", app);
            } else {
                main.putValue("Plugin-Id", id);
                main.putValue("Plugin-Version", version);
                if (dependsOn != null) {
                    main.putValue("Plugin-Dependencies", dependsOn);
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (JarOutputStream out = new JarOutputStream(bytes, manifest)) {
                out.putNextEntry(new JarEntry("META-INF/blocktics/plugin.json"));
                out.write("""
                    {"id":"%s","name":"%s","version":"%s","coreVersionRange":"%s","category":"demo",
                     "requires":[%s],"permissions":[%s]%s%s}
                    """.formatted(id, id, version, core, quoted(requires), quoted(permissions),
                        type == null ? "" : ",\"moduleType\":\"" + type + "\"",
                        config == null ? "" : ",\"configClass\":\"" + config + "\"")
                    .getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
                for (var entry : classes.entrySet()) {
                    out.putNextEntry(new JarEntry(entry.getKey()));
                    out.write(entry.getValue());
                    out.closeEntry();
                }
                if (view != null) {
                    out.putNextEntry(new JarEntry("templates/" + view + ".html"));
                    out.write(html.getBytes(StandardCharsets.UTF_8));
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        }

        private static String quoted(List<String> values) {
            return values.stream().map(v -> "\"" + v + "\"").collect(Collectors.joining(","));
        }
    }
}
