package io.blocktics.lifecycle.plugin;

import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Lo que el núcleo activa para sus propios beans y cada módulo hot-deploy necesita en su contexto:
 * permisos por método ({@code @PreAuthorize}) y transacciones ({@code @Transactional}).
 *
 * <p>Un sub-contexto hijo no hereda los post-procesadores del padre. Sin esto, esas anotaciones se ignoran
 * en silencio dentro de los módulos. El gestor de transacciones sí se hereda: es el del núcleo, salvo que el
 * módulo defina el suyo.</p>
 *
 * <p>Se usan proxies de clase para que un controlador que implemente una interfaz conserve sus rutas.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity(proxyTargetClass = true)
@EnableTransactionManagement(proxyTargetClass = true)
class PluginInfrastructureConfig {
}
