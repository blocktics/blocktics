package io.blocktics.core.boot;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint público y liviano de retroalimentación del estado de arranque.
 * No expone PII, secretos ni detalles internos de configuración.
 */
@RestController
@RequestMapping("/api/v1/system")
public class BootStatusController {

    private final BootProgressTracker tracker;

    public BootStatusController(BootProgressTracker tracker) {
        this.tracker = tracker;
    }

    @GetMapping("/boot-status")
    public ResponseEntity<BootProgressTracker.BootStatusSnapshot> bootStatus() {
        return ResponseEntity.ok(tracker.snapshot());
    }
}
