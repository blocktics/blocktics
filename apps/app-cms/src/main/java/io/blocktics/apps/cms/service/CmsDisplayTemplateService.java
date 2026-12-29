package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.repository.CmsDisplayTemplateRepository;
import io.blocktics.apps.cms.widget.PageWidgetCatalog;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Servicio CRUD y resolución de Plantillas de Visualización (ADT) para widgets de página CMS.
 * Todas las operaciones están scoped al tenant actual ({@code instanceId}).
 */
@Service
@Transactional
public class CmsDisplayTemplateService {

    private final CmsDisplayTemplateRepository repository;
    private final PageWidgetCatalog widgetCatalog;
    private final PlatformAPI platformAPI;

    public CmsDisplayTemplateService(CmsDisplayTemplateRepository repository,
                                     PageWidgetCatalog widgetCatalog,
                                     PlatformAPI platformAPI) {
        this.repository = repository;
        this.widgetCatalog = widgetCatalog;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<CmsDisplayTemplate> findAll(String widgetCode) {
        UUID instanceId = currentInstanceId();
        if (widgetCode != null && !widgetCode.isBlank()) {
            return repository.findByInstanceIdAndWidgetCodeOrderByNameAsc(instanceId, widgetCode.trim().toLowerCase());
        }
        return repository.findByInstanceIdOrderByWidgetCodeAscNameAsc(instanceId);
    }

    @Transactional(readOnly = true)
    public List<CmsDisplayTemplate> findActiveForSite(UUID siteId, String widgetCode) {
        return repository.findActiveForSiteIncludingGlobal(
                currentInstanceId(),
                siteId,
                (widgetCode != null && !widgetCode.isBlank()) ? widgetCode.trim().toLowerCase() : null
        );
    }

    @Transactional(readOnly = true)
    public Optional<CmsDisplayTemplate> findById(UUID id) {
        return repository.findByIdAndInstanceId(id, currentInstanceId());
    }

    public CmsDisplayTemplate create(CmsDisplayTemplate input) {
        UUID instanceId = currentInstanceId();
        String widgetCode = validateWidgetCode(input.getWidgetCode());
        String code = normalizeCode(
                input.getCode() != null && !input.getCode().isBlank() ? input.getCode() : widgetCode + "-" + input.getName()
        );
        if (repository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe una plantilla ADT con el código '" + code + "'");
        }
        if (input.getTemplateBody() == null || input.getTemplateBody().isBlank()) {
            throw new IllegalArgumentException("El contenido HTML de la plantilla ADT es obligatorio");
        }

        CmsDisplayTemplate entity = new CmsDisplayTemplate();
        entity.setInstanceId(instanceId);
        entity.setSiteId(input.getSiteId());
        entity.setWidgetCode(widgetCode);
        entity.setCode(code);
        entity.setName(input.getName().trim());
        entity.setDescription(input.getDescription());
        entity.setTemplateBody(input.getTemplateBody());
        entity.setIsDefault(Boolean.TRUE.equals(input.getIsDefault()));
        entity.setIsActive(input.getIsActive() == null || input.getIsActive());
        return repository.save(entity);
    }

    public Optional<CmsDisplayTemplate> update(UUID id, CmsDisplayTemplate updated) {
        UUID instanceId = currentInstanceId();
        return repository.findByIdAndInstanceId(id, instanceId).map(existing -> {
            String widgetCode = validateWidgetCode(updated.getWidgetCode());
            String newCode = normalizeCode(
                    updated.getCode() != null && !updated.getCode().isBlank() ? updated.getCode() : existing.getCode()
            );
            if (!newCode.equals(existing.getCode()) && repository.existsByInstanceIdAndCode(instanceId, newCode)) {
                throw new IllegalArgumentException("Ya existe otra plantilla ADT con el código '" + newCode + "'");
            }
            if (updated.getTemplateBody() == null || updated.getTemplateBody().isBlank()) {
                throw new IllegalArgumentException("El contenido HTML de la plantilla ADT es obligatorio");
            }

            existing.setSiteId(updated.getSiteId());
            existing.setWidgetCode(widgetCode);
            existing.setCode(newCode);
            existing.setName(updated.getName().trim());
            existing.setDescription(updated.getDescription());
            existing.setTemplateBody(updated.getTemplateBody());
            existing.setIsDefault(Boolean.TRUE.equals(updated.getIsDefault()));
            existing.setIsActive(updated.getIsActive() == null || updated.getIsActive());
            return repository.save(existing);
        });
    }

    public boolean delete(UUID id) {
        return repository.findByIdAndInstanceId(id, currentInstanceId()).map(existing -> {
            repository.delete(existing);
            return true;
        }).orElse(false);
    }

    /**
     * Resuelve el cuerpo HTML de la plantilla ADT a usar para renderizar un widget en una página pública/privada:
     * 1. Si el bloque tiene {@code displayTemplateId} explícito y está activo, usa ese ADT.
     * 2. Si existe un ADT marcado {@code isDefault=true} para ese sitio o instancia, lo usa.
     * 3. Si no, retorna la plantilla ADT integrada por defecto del catálogo.
     */
    @Transactional(readOnly = true)
    public Optional<String> resolveTemplateBody(UUID instanceId,
                                                UUID siteId,
                                                String widgetCode,
                                                UUID explicitTemplateId) {
        if (explicitTemplateId != null) {
            Optional<String> explicit = repository.findByIdAndInstanceId(explicitTemplateId, instanceId)
                    .filter(t -> Boolean.TRUE.equals(t.getIsActive()))
                    .map(CmsDisplayTemplate::getTemplateBody);
            if (explicit.isPresent()) {
                return explicit;
            }
        }

        List<CmsDisplayTemplate> defaults = repository.findDefaultForWidget(instanceId, siteId, widgetCode);
        if (!defaults.isEmpty()) {
            return Optional.of(defaults.get(0).getTemplateBody());
        }

        return widgetCatalog.findByCode(widgetCode).map(def -> def.defaultTemplate());
    }

    private String validateWidgetCode(String widgetCode) {
        if (widgetCode == null || widgetCode.isBlank()) {
            throw new IllegalArgumentException("Debe seleccionar el componente (widget) asociado a la plantilla");
        }
        String normalized = widgetCode.trim().toLowerCase();
        if (widgetCatalog.findByCode(normalized).isEmpty()) {
            throw new IllegalArgumentException("Widget desconocido: '" + widgetCode + "'");
        }
        return normalized;
    }

    private String normalizeCode(String raw) {
        String normalized = Normalizer.normalize(raw == null ? "adt" : raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "adt-" + UUID.randomUUID().toString().substring(0, 6) : normalized;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
