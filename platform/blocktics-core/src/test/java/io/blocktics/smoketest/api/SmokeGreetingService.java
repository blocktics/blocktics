package io.blocktics.smoketest.api;

/**
 * Contrato "-api" de prueba para el smoke test de módulos PF4J encadenados (ADR-0061).
 *
 * <p>Está en {@code io.blocktics.*} porque {@code Pf4jPluginRuntime} solo exporta al contexto compartido
 * los beans de un módulo {@code service} que implementan interfaces de ese espacio. Es una interfaz:
 * el escaneo de componentes del core no la registra como bean.</p>
 */
public interface SmokeGreetingService {

    String greet(String name);
}
