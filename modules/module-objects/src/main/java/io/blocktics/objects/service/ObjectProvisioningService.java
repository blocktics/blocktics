package io.blocktics.objects.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.ObjectProvisioningAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Aprovisionamiento declarativo e idempotente de Objetos Dinámicos (definiciones, relaciones y
 * registros iniciales) con la instancia explícita. Lo consume el Site Initializer de {@code app-cms}
 * a través de {@link ObjectProvisioningAPI}.
 */
@Service
@Transactional
public class ObjectProvisioningService implements ObjectProvisioningAPI {

    private static final Logger log = LoggerFactory.getLogger(ObjectProvisioningService.class);

    private final ObjectDefinitionRepository definitionRepository;
    private final ObjectRelationshipRepository relationshipRepository;
    private final ObjectDefinitionService definitionService;
    private final ObjectEntryService entryService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ObjectProvisioningService(ObjectDefinitionRepository definitionRepository,
                                     ObjectRelationshipRepository relationshipRepository,
                                     ObjectDefinitionService definitionService,
                                     ObjectEntryService entryService) {
        this.definitionRepository = definitionRepository;
        this.relationshipRepository = relationshipRepository;
        this.definitionService = definitionService;
        this.entryService = entryService;
    }

    @Override
    public ObjectProvisionResult ensureObject(UUID instanceId, UUID siteId, ObjectSpec spec) {
        requireInstance(instanceId);
        if (spec == null || isBlank(spec.name()) && isBlank(spec.code())) {
            throw new IllegalArgumentException("objects.json: cada objeto necesita 'code' o 'name'.");
        }
        String code = definitionService.normalizeObjectCode(!isBlank(spec.code()) ? spec.code() : spec.name());
        String fieldsJson = toJson(spec.fields() != null ? spec.fields() : List.of());

        Optional<ObjectDefinition> existing = definitionRepository.findByInstanceIdAndCode(instanceId, code);
        if (existing.isEmpty()) {
            ObjectDefinition form = new ObjectDefinition();
            form.setCode(code);
            form.setName(!isBlank(spec.name()) ? spec.name() : code);
            form.setPluralName(spec.pluralName());
            form.setDescription(spec.description());
            form.setSiteId(siteId);
            form.setSiteScoped(spec.siteScoped());
            ObjectDefinition created = definitionService.createInInstance(instanceId, form, fieldsJson);
            definitionService.publishInInstance(instanceId, created.getId());
            definitionService.initAdminViewInInstance(instanceId, created.getId(), spec.adminView());
            log.info("Objeto declarativo '{}' creado y publicado (instance={})", code, instanceId);
            return new ObjectProvisionResult(code, true, true, List.of());
        }

        ObjectDefinition def = existing.get();
        List<String> added = (spec.fields() != null && !spec.fields().isEmpty())
                ? definitionService.addMissingFieldsInInstance(instanceId, def.getId(), fieldsJson)
                : List.of();
        boolean published = false;
        if (!def.isPublished()) {
            definitionService.publishInInstance(instanceId, def.getId());
            published = true;
        }
        if (spec.siteScoped()) {
            definitionService.enableSiteScopeInInstance(instanceId, def.getId());
        }
        definitionService.initAdminViewInInstance(instanceId, def.getId(), spec.adminView());
        return new ObjectProvisionResult(code, false, published, added);
    }

    @Override
    public boolean ensureRelationship(UUID instanceId, RelationshipSpec spec) {
        requireInstance(instanceId);
        if (spec == null || isBlank(spec.sourceCode()) || isBlank(spec.targetCode())) {
            throw new IllegalArgumentException("objects.json: cada relación necesita objeto origen y 'target'.");
        }
        String sourceCode = definitionService.normalizeObjectCode(spec.sourceCode());
        String targetCode = definitionService.normalizeObjectCode(spec.targetCode());
        ObjectDefinition source = definitionRepository.findByInstanceIdAndCode(instanceId, sourceCode)
                .orElseThrow(() -> new IllegalArgumentException("Objeto origen de relación no encontrado: " + sourceCode));
        ObjectDefinition target = definitionRepository.findByInstanceIdAndCode(instanceId, targetCode)
                .orElseThrow(() -> new IllegalArgumentException("Objeto destino de relación no encontrado: " + targetCode));

        String label = !isBlank(spec.label()) ? spec.label().trim() : target.getName();
        String relName = definitionService.normalizeRelationshipName(spec.name(), label);
        if (relationshipRepository.existsBySourceObjectIdAndName(source.getId(), relName)) {
            return false;
        }
        definitionService.addRelationshipInInstance(instanceId, source.getId(), target.getId(), label, relName, parseType(spec.type()));
        log.info("Relación declarativa '{}' creada: {} -> {} (instance={})", relName, sourceCode, targetCode, instanceId);
        return true;
    }

    @Override
    public int seedEntries(UUID instanceId, UUID siteId, String objectCode, String keyField, List<Map<String, Object>> entries) {
        requireInstance(instanceId);
        if (entries == null || entries.isEmpty()) {
            return 0;
        }
        String code = definitionService.normalizeObjectCode(objectCode);
        String key = isBlank(keyField) ? null : keyField.trim().toLowerCase(Locale.ROOT);

        if (key == null && entryService.countEntries(instanceId, code) > 0) {
            log.debug("object-entries: '{}' ya tiene registros y no declara keyField — omitiendo", code);
            return 0;
        }

        int inserted = 0;
        List<String> seenKeys = new ArrayList<>();
        for (Map<String, Object> values : entries) {
            if (values == null || values.isEmpty()) {
                continue;
            }
            if (key != null) {
                Object keyValue = values.get(key);
                if (keyValue == null || keyValue.toString().isBlank()) {
                    throw new IllegalArgumentException("object-entries: un registro de '" + code + "' no tiene valor en keyField '" + key + "'.");
                }
                String normalizedKey = keyValue.toString().trim();
                if (seenKeys.contains(normalizedKey)
                        || entryService.findFirstByField(instanceId, code, key, normalizedKey).isPresent()) {
                    continue;
                }
                seenKeys.add(normalizedKey);
            }
            entryService.createEntry(instanceId, siteId, null, code, values);
            inserted++;
        }
        if (inserted > 0) {
            log.info("object-entries: {} registros insertados en '{}' (instance={})", inserted, code, instanceId);
        }
        return inserted;
    }

    private ObjectRelationship.RelationshipType parseType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ObjectRelationship.RelationshipType.ONE_TO_MANY;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return switch (normalized) {
            case "MANY_TO_MANY", "N:M", "N_M" -> ObjectRelationship.RelationshipType.MANY_TO_MANY;
            case "ONE_TO_MANY", "1:N", "1_N" -> ObjectRelationship.RelationshipType.ONE_TO_MANY;
            default -> throw new IllegalArgumentException("Tipo de relación no soportado: '" + raw + "'. Usa ONE_TO_MANY o MANY_TO_MANY.");
        };
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Campos de objeto no serializables: " + e.getMessage(), e);
        }
    }

    private void requireInstance(UUID instanceId) {
        if (instanceId == null) {
            throw new IllegalArgumentException("instanceId es obligatorio.");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private org.springframework.beans.factory.ObjectProvider<io.blocktics.objects.dashboard.DashboardService> dashboardService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setDashboardService(org.springframework.beans.factory.ObjectProvider<io.blocktics.objects.dashboard.DashboardService> dashboardService) {
        this.dashboardService = dashboardService;
    }

    @Override
    public boolean ensureDashboard(UUID instanceId, DashboardSpec spec) {
        io.blocktics.objects.dashboard.DashboardService service = dashboardService != null ? dashboardService.getIfAvailable() : null;
        return service != null && service.ensureFromSpec(instanceId, spec);
    }
}
