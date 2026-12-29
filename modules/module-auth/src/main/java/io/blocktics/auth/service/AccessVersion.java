package io.blocktics.auth.service;

import io.blocktics.platform.event.AccessChangedEvent;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Contador de cambios de acceso (ADR-0057). Cada {@link AccessChangedEvent} lo incrementa (al confirmar la transacción); una sesión
 * cuyo usuario se cargó con una versión anterior se recalcula en su siguiente petición
 * ({@link io.blocktics.auth.security.AccessRefreshFilter}).
 *
 * <p>Vive en memoria: con varias réplicas, un cambio solo se ve al instante en la réplica que lo hizo;
 * las demás lo verán cuando el usuario vuelva a iniciar sesión. Ver pendientes del ADR-0057.</p>
 */
@Component
public class AccessVersion {

    private final AtomicLong version = new AtomicLong();

    public long current() {
        return version.get();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onAccessChanged(AccessChangedEvent event) {
        version.incrementAndGet();
    }
}
