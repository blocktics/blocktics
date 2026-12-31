package io.blocktics.apps.cms.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Datos del editor de contenidos dentro de la página (RULE-CONTENT-009). */
public final class InlineContent {

    private InlineContent() {}

    /** Fila del listado para elegir un contenido. */
    public record Item(UUID id, String title, String excerpt, String category, UUID structureId, String structure,
                       String status, boolean global, LocalDateTime updatedAt) {}

    public record Template(UUID id, String name, boolean isDefault) {}

    public record Structure(UUID id, String name, String description, List<Map<String, Object>> fields, List<Template> templates) {}

    public record Language(String code, String label) {}

    /**
     * Contenido abierto en el editor. {@code locale} vacío = idioma del sitio; {@code version} identifica lo que se leyó,
     * para no pisar los cambios de otra persona. {@code pages} son las páginas donde aparece.
     */
    public record Detail(UUID id, String title, String excerpt, String category, String status, boolean global,
                         Structure structure, UUID templateId, Map<String, Object> data, String locale, String version,
                         List<Language> languages, List<String> pages, boolean canPublish) {}

    /** Lo necesario para dibujar el contenido en la página sin recargarla. */
    public record Card(UUID id, String title, String category, String status, boolean global, boolean structured,
                       String windowLabel, boolean outOfWindow, String html) {}

    public record SaveRequest(String title, String excerpt, String category, UUID structureId, UUID templateId,
                              Map<String, Object> data, String locale, String version, boolean publish) {}
}
