package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.ContentTemplateRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;

/**
 * Servicio de gestión de Plantillas de Visualización de Contenidos Web.
 * Regla de cardinalidad: una estructura puede tener múltiples plantillas,
 * pero cada plantilla pertenece obligatoriamente a una única estructura.
 */
@Service
@Transactional
public class ContentTemplateService {

    private static final Logger log = LoggerFactory.getLogger(ContentTemplateService.class);

    private final ContentTemplateRepository templateRepository;
    private final ContentStructureRepository structureRepository;
    private final ContentRepository contentRepository;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public ContentTemplateService(ContentTemplateRepository templateRepository,
                                  ContentStructureRepository structureRepository,
                                  ContentRepository contentRepository,
                                  SiteRepository siteRepository,
                                  PlatformAPI platformAPI) {
        this.templateRepository = templateRepository;
        this.structureRepository = structureRepository;
        this.contentRepository = contentRepository;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<ContentTemplate> findAll(UUID structureId) {
        UUID instanceId = currentInstanceId();
        if (structureId != null) {
            return templateRepository.findByInstanceIdAndStructureIdOrderByIsDefaultDescNameAsc(instanceId, structureId);
        }
        return templateRepository.findByInstanceIdOrderByNameAsc(instanceId);
    }

    @Transactional(readOnly = true)
    public List<ContentTemplate> findForScope(UUID siteId, boolean globalOnly, UUID structureId) {
        UUID instanceId = currentInstanceId();
        if (globalOnly || siteId == null) {
            return structureId != null
                ? templateRepository.findByInstanceIdAndSiteIdIsNullAndStructureIdOrderByIsDefaultDescNameAsc(instanceId, structureId)
                : templateRepository.findByInstanceIdAndSiteIdIsNullOrderByIsDefaultDescNameAsc(instanceId);
        }
        return templateRepository.findForSiteIncludingGlobal(instanceId, siteId, structureId);
    }

    @Transactional(readOnly = true)
    public List<ContentTemplate> findActiveByStructure(UUID structureId, UUID siteId) {
        UUID instanceId = currentInstanceId();
        if (structureId == null) return List.of();
        if (siteId == null) {
            return templateRepository.findByInstanceIdAndStructureIdAndIsActiveTrueOrderByIsDefaultDescNameAsc(instanceId, structureId);
        }
        return templateRepository.findActiveForStructureAndSite(instanceId, structureId, siteId);
    }

    @Transactional(readOnly = true)
    public Optional<ContentTemplate> findById(UUID id) {
        return templateRepository.findByIdAndInstanceId(id, currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Optional<ContentTemplate> resolveTemplateForContent(UUID instanceId, UUID siteId, UUID structureId, UUID templateId) {
        if (templateId != null) {
            Optional<ContentTemplate> direct = templateRepository.findByIdAndInstanceId(templateId, instanceId)
                .filter(t -> Boolean.TRUE.equals(t.getIsActive()))
                .filter(t -> structureId == null || structureId.equals(t.getStructureId()));
            if (direct.isPresent()) {
                return direct;
            }
        }
        if (structureId != null) {
            List<ContentTemplate> defaults = templateRepository.findDefaultForStructure(instanceId, structureId, siteId);
            if (!defaults.isEmpty()) {
                return Optional.of(defaults.get(0));
            }
            List<ContentTemplate> active = templateRepository.findByInstanceIdAndStructureIdAndIsActiveTrueOrderByIsDefaultDescNameAsc(instanceId, structureId);
            if (!active.isEmpty()) {
                return Optional.of(active.get(0));
            }
        }
        return Optional.empty();
    }

    public ContentTemplate create(ContentTemplate form) {
        UUID instanceId = currentInstanceId();
        validateForm(form, instanceId);

        String code = normalizeCode(form.getCode() != null && !form.getCode().isBlank() ? form.getCode() : form.getName());
        if (templateRepository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe una plantilla de contenido con el código '" + code + "'.");
        }

        ContentTemplate entity = new ContentTemplate();
        entity.setInstanceId(instanceId);
        entity.setSiteId(form.getSiteId());
        entity.setStructureId(form.getStructureId());
        entity.setName(form.getName().trim());
        entity.setCode(code);
        entity.setDescription(form.getDescription());
        entity.setTemplateBody(form.getTemplateBody());
        entity.setIsDefault(Boolean.TRUE.equals(form.getIsDefault()));
        entity.setIsActive(form.getIsActive() == null || form.getIsActive());

        if (Boolean.TRUE.equals(entity.getIsDefault())) {
            clearPreviousDefault(instanceId, entity.getStructureId(), entity.getSiteId(), null);
        }

        ContentTemplate saved = templateRepository.save(entity);
        log.info("Plantilla de contenido creada: {} para estructura {}", saved.getCode(), saved.getStructureId());
        return saved;
    }

    public ContentTemplate update(UUID id, ContentTemplate form) {
        UUID instanceId = currentInstanceId();
        ContentTemplate existing = templateRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Plantilla de contenido no encontrada."));

        validateForm(form, instanceId);

        String code = normalizeCode(form.getCode() != null && !form.getCode().isBlank() ? form.getCode() : existing.getCode());
        if (!code.equals(existing.getCode()) && templateRepository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe otra plantilla de contenido con el código '" + code + "'.");
        }

        existing.setSiteId(form.getSiteId());
        existing.setStructureId(form.getStructureId());
        existing.setName(form.getName().trim());
        existing.setCode(code);
        existing.setDescription(form.getDescription());
        existing.setTemplateBody(form.getTemplateBody());
        existing.setIsDefault(Boolean.TRUE.equals(form.getIsDefault()));
        existing.setIsActive(form.getIsActive() != null && form.getIsActive());

        if (Boolean.TRUE.equals(existing.getIsDefault())) {
            clearPreviousDefault(instanceId, existing.getStructureId(), existing.getSiteId(), existing.getId());
        }

        ContentTemplate saved = templateRepository.save(existing);
        log.info("Plantilla de contenido actualizada: {} ({})", saved.getCode(), saved.getId());
        return saved;
    }

    public void delete(UUID id) {
        UUID instanceId = currentInstanceId();
        ContentTemplate existing = templateRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Plantilla de contenido no encontrada."));

        long usageCount = contentRepository.countByTemplateIdAndInstanceId(id, instanceId);
        if (usageCount > 0) {
            throw new IllegalStateException(
                "No se puede eliminar la plantilla porque está asignada a " + usageCount + " contenido(s)."
            );
        }

        templateRepository.delete(existing);
        log.info("Plantilla de contenido eliminada: {} ({})", existing.getCode(), id);
    }

    private void validateForm(ContentTemplate form, UUID instanceId) {
        if (form.getStructureId() == null) {
            throw new IllegalArgumentException("Toda plantilla debe estar asociada a una estructura de contenido.");
        }
        Optional<ContentStructure> structureOpt = structureRepository.findByIdAndInstanceId(form.getStructureId(), instanceId);
        if (structureOpt.isEmpty()) {
            throw new IllegalArgumentException("La estructura asociada no existe o no pertenece al tenant actual.");
        }
        ContentStructure structure = structureOpt.get();
        if (form.getSiteId() == null && structure.getSiteId() != null) {
            throw new IllegalArgumentException("Una plantilla global solo puede asociarse a una estructura global.");
        }
        if (form.getSiteId() != null && structure.getSiteId() != null && !form.getSiteId().equals(structure.getSiteId())) {
            throw new IllegalArgumentException("Una plantilla de sitio solo puede asociarse a una estructura global o del mismo sitio.");
        }
        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre de la plantilla es obligatorio.");
        }
        if (form.getTemplateBody() == null || form.getTemplateBody().isBlank()) {
            throw new IllegalArgumentException("El cuerpo HTML de la plantilla es obligatorio.");
        }
        if (form.getSiteId() != null && siteRepository.findByIdAndInstanceId(form.getSiteId(), instanceId).isEmpty()) {
            throw new IllegalArgumentException("El sitio seleccionado no pertenece al tenant actual.");
        }
    }

    private void clearPreviousDefault(UUID instanceId, UUID structureId, UUID siteId, UUID excludeId) {
        List<ContentTemplate> existing = templateRepository
            .findByInstanceIdAndStructureIdOrderByIsDefaultDescNameAsc(instanceId, structureId);
        for (ContentTemplate t : existing) {
            if (Boolean.TRUE.equals(t.getIsDefault())
                    && Objects.equals(t.getSiteId(), siteId)
                    && (excludeId == null || !excludeId.equals(t.getId()))) {
                t.setIsDefault(false);
                templateRepository.save(t);
            }
        }
    }

    private String normalizeCode(String raw) {
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String clean = ascii.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
        return clean.isEmpty() ? "plantilla-" + UUID.randomUUID().toString().substring(0, 6) : clean;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
