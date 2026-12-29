package io.blocktics.objects.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.event.DynamicPermissionsChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;

/**
 * Servicio de gestión de definiciones de Objetos Dinámicos, sus relaciones (1:N / N:M)
 * y su publicación física en PostgreSQL vía {@link ObjectSchemaManager}.
 */
@Service
@Transactional
public class ObjectDefinitionService {

    private static final Logger log = LoggerFactory.getLogger(ObjectDefinitionService.class);

    public static final Set<String> ALLOWED_FIELD_TYPES = Set.of(
        "text", "email", "phone", "textarea", "richtext", "number", "date", "boolean", "select", "image", "file", "repeatable"
    );

    private final ObjectDefinitionRepository definitionRepository;
    private final ObjectRelationshipRepository relationshipRepository;
    private final ObjectSchemaManager schemaManager;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ObjectDefinitionService(ObjectDefinitionRepository definitionRepository,
                                   ObjectRelationshipRepository relationshipRepository,
                                   ObjectSchemaManager schemaManager,
                                   PlatformAPI platformAPI) {
        this.definitionRepository = definitionRepository;
        this.relationshipRepository = relationshipRepository;
        this.schemaManager = schemaManager;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<ObjectDefinition> findAll() {
        return definitionRepository.findByInstanceIdOrderByNameAsc(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<ObjectDefinition> findPublished() {
        return definitionRepository.findByInstanceIdAndStatusOrderByNameAsc(
            currentInstanceId(), ObjectDefinition.ObjectStatus.PUBLISHED
        );
    }

    @Transactional(readOnly = true)
    public Optional<ObjectDefinition> findById(UUID id) {
        return definitionRepository.findByIdAndInstanceId(id, currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Optional<ObjectDefinition> findByCode(String code) {
        return definitionRepository.findByInstanceIdAndCode(currentInstanceId(), code);
    }

    @Transactional(readOnly = true)
    public List<ObjectRelationship> findOutgoingRelationships(UUID objectId) {
        return relationshipRepository.findByInstanceIdAndSourceObjectIdOrderByLabelAsc(currentInstanceId(), objectId);
    }

    @Transactional(readOnly = true)
    public List<ObjectRelationship> findIncomingRelationships(UUID objectId) {
        return relationshipRepository.findByInstanceIdAndTargetObjectIdOrderByLabelAsc(currentInstanceId(), objectId);
    }

    @Transactional(readOnly = true)
    public Map<UUID, Long> countRelationships(List<ObjectDefinition> defs) {
        UUID instanceId = currentInstanceId();
        Map<UUID, Long> counts = new HashMap<>();
        for (ObjectDefinition d : defs) {
            long total = relationshipRepository.countBySourceObjectIdAndInstanceId(d.getId(), instanceId)
                       + relationshipRepository.countByTargetObjectIdAndInstanceId(d.getId(), instanceId);
            counts.put(d.getId(), total);
        }
        return counts;
    }

    public ObjectDefinition create(ObjectDefinition form, String fieldsJson) {
        return createInInstance(currentInstanceId(), form, fieldsJson);
    }

    /**
     * Igual que {@link #create(ObjectDefinition, String)} pero con la instancia explícita, para
     * aprovisionamiento declarativo sin usuario autenticado.
     */
    public ObjectDefinition createInInstance(UUID instanceId, ObjectDefinition form, String fieldsJson) {
        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre del objeto es obligatorio.");
        }
        String code = normalizeCode(form.getCode() != null && !form.getCode().isBlank() ? form.getCode() : form.getName());
        if (definitionRepository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe un objeto con el código '" + code + "'.");
        }

        List<Map<String, Object>> validatedFields = parseAndValidateFields(fieldsJson);
        String tableName = schemaManager.buildTableName(instanceId);

        ObjectDefinition entity = new ObjectDefinition();
        entity.setInstanceId(instanceId);
        entity.setSiteId(form.getSiteId());
        entity.setName(form.getName().trim());
        entity.setPluralName(form.getPluralName() != null && !form.getPluralName().isBlank()
            ? form.getPluralName().trim()
            : form.getName().trim() + "s");
        entity.setCode(code);
        entity.setTableName(tableName);
        entity.setDescription(form.getDescription());
        entity.setSiteScoped(form.isSiteScoped());
        entity.setStatus(ObjectDefinition.ObjectStatus.DRAFT);
        entity.setFields(validatedFields);

        ObjectDefinition saved = definitionRepository.save(entity);
        log.info("Objeto dinámico creado en borrador: {} -> tabla {}", saved.getCode(), saved.getTableName());
        return saved;
    }

    public ObjectDefinition update(UUID id, ObjectDefinition form, String fieldsJson) {
        UUID instanceId = currentInstanceId();
        ObjectDefinition existing = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));

        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre del objeto es obligatorio.");
        }

        List<Map<String, Object>> validatedFields = parseAndValidateFields(fieldsJson);

        existing.setName(form.getName().trim());
        existing.setPluralName(form.getPluralName() != null && !form.getPluralName().isBlank()
            ? form.getPluralName().trim()
            : existing.getPluralName());
        existing.setDescription(form.getDescription());
        existing.setSiteScoped(form.isSiteScoped());
        existing.setFields(validatedFields);

        // En borrador se puede ajustar el código lógico; el nombre físico de tabla es genérico e inmutable
        if (!existing.isPublished() && form.getCode() != null && !form.getCode().isBlank()) {
            String newCode = normalizeCode(form.getCode());
            if (!newCode.equals(existing.getCode())) {
                if (definitionRepository.existsByInstanceIdAndCode(instanceId, newCode)) {
                    throw new IllegalArgumentException("Ya existe otro objeto con el código '" + newCode + "'.");
                }
                existing.setCode(newCode);
            }
        }

        ObjectDefinition saved = definitionRepository.save(existing);

        // Si ya estaba publicado, sincronizar columnas aditivas en PostgreSQL
        if (saved.isPublished()) {
            schemaManager.publishTable(saved);
            permissionsChanged(instanceId);
        }
        return saved;
    }

    /**
     * Publica el objeto: crea/sincroniza la tabla física en PostgreSQL y materializa
     * cualquier relación pendiente cuyos dos extremos estén publicados.
     */
    public ObjectDefinition publish(UUID id) {
        return publishInInstance(currentInstanceId(), id);
    }

    /** Igual que {@link #publish(UUID)} con la instancia explícita. */
    public ObjectDefinition publishInInstance(UUID instanceId, UUID id) {
        ObjectDefinition def = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));

        if (def.getFields() == null || def.getFields().isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un campo antes de publicar el objeto.");
        }

        schemaManager.publishTable(def);
        def.setStatus(ObjectDefinition.ObjectStatus.PUBLISHED);
        ObjectDefinition saved = definitionRepository.save(def);

        // Aplicar relaciones salientes y entrantes pendientes si ambos objetos están publicados
        applyPendingRelationships(instanceId, saved);

        permissionsChanged(instanceId);
        return saved;
    }

    public ObjectRelationship addRelationship(UUID sourceObjectId,
                                              UUID targetObjectId,
                                              String label,
                                              String name,
                                              ObjectRelationship.RelationshipType type) {
        return addRelationshipInInstance(currentInstanceId(), sourceObjectId, targetObjectId, label, name, type);
    }

    /** Igual que {@link #addRelationship} con la instancia explícita. */
    public ObjectRelationship addRelationshipInInstance(UUID instanceId,
                                                        UUID sourceObjectId,
                                                        UUID targetObjectId,
                                                        String label,
                                                        String name,
                                                        ObjectRelationship.RelationshipType type) {
        ObjectDefinition source = definitionRepository.findByIdAndInstanceId(sourceObjectId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto origen no encontrado."));
        ObjectDefinition target = definitionRepository.findByIdAndInstanceId(targetObjectId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto destino no encontrado."));

        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("La etiqueta de la relación es obligatoria.");
        }
        String relName = normalizeRelationshipName(name, label);
        if (relationshipRepository.existsBySourceObjectIdAndName(sourceObjectId, relName)) {
            throw new IllegalArgumentException("Ya existe una relación con el nombre '" + relName + "' en este objeto.");
        }

        ObjectRelationship rel = new ObjectRelationship();
        rel.setInstanceId(instanceId);
        rel.setSourceObjectId(sourceObjectId);
        rel.setTargetObjectId(targetObjectId);
        rel.setName(relName);
        rel.setLabel(label.trim());
        rel.setRelationshipType(type != null ? type : ObjectRelationship.RelationshipType.ONE_TO_MANY);

        if (rel.getRelationshipType() == ObjectRelationship.RelationshipType.ONE_TO_MANY) {
            rel.setFkColumnName(schemaManager.buildFkColumnName());
        } else {
            rel.setJoinTableName(schemaManager.buildJoinTableName(instanceId));
        }
        rel.setAppliedToDb(false);

        if (source.isPublished() && target.isPublished()) {
            schemaManager.applyRelationship(rel, source, target);
            rel.setAppliedToDb(true);
        }

        return relationshipRepository.save(rel);
    }

    public void deleteRelationship(UUID relationshipId) {
        UUID instanceId = currentInstanceId();
        ObjectRelationship rel = relationshipRepository.findByIdAndInstanceId(relationshipId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Relación no encontrada."));
        if (Boolean.TRUE.equals(rel.getAppliedToDb())) {
            throw new IllegalStateException("No se puede eliminar una relación ya aplicada en base de datos para preservar la integridad de datos.");
        }
        relationshipRepository.delete(rel);
    }

    public void delete(UUID id) {
        UUID instanceId = currentInstanceId();
        ObjectDefinition def = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
        if (def.isPublished()) {
            throw new IllegalStateException("No se puede eliminar un objeto ya publicado con tabla física activa.");
        }
        definitionRepository.delete(def);
    }

    /**
     * Agrega a un objeto existente los campos declarados que aún no tiene (sin tocar los existentes)
     * y, si está publicado, crea sus columnas. Devuelve los nombres de los campos agregados.
     */
    public List<String> addMissingFieldsInInstance(UUID instanceId, UUID id, String fieldsJson) {
        ObjectDefinition existing = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
        List<Map<String, Object>> declared = parseAndValidateFields(fieldsJson);
        List<Map<String, Object>> current = existing.getFields() != null ? new ArrayList<>(existing.getFields()) : new ArrayList<>();
        Set<String> currentNames = new HashSet<>();
        for (Map<String, Object> f : current) {
            if (f.get("name") != null) currentNames.add(f.get("name").toString());
        }
        List<String> added = new ArrayList<>();
        for (Map<String, Object> f : declared) {
            String fname = f.get("name").toString();
            if (currentNames.add(fname)) {
                current.add(f);
                added.add(fname);
            }
        }
        if (added.isEmpty()) {
            return added;
        }
        existing.setFields(current);
        ObjectDefinition saved = definitionRepository.save(existing);
        if (saved.isPublished()) {
            schemaManager.publishTable(saved);
        }
        log.info("Objeto '{}': campos agregados {}", saved.getCode(), added);
        return added;
    }

    /** Guarda la vista de gestión del objeto, validada contra sus campos. */
    public ObjectDefinition updateAdminView(UUID id, Map<String, Object> rawView) {
        ObjectDefinition existing = definitionRepository.findByIdAndInstanceId(id, currentInstanceId())
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
        existing.setAdminView(io.blocktics.objects.view.AdminView.validate(rawView, existing.getFields()));
        return definitionRepository.save(existing);
    }

    /**
     * Aprovisionamiento declarativo: pone la vista de gestión solo si el objeto aún no tiene una, para no pisar
     * lo que alguien configuró en el panel. Devuelve {@code true} si la puso.
     */
    public boolean initAdminViewInInstance(UUID instanceId, UUID id, Map<String, Object> rawView) {
        if (rawView == null || rawView.isEmpty()) {
            return false;
        }
        ObjectDefinition existing = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
        if (existing.getAdminView() != null && !existing.getAdminView().isEmpty()) {
            return false;
        }
        existing.setAdminView(io.blocktics.objects.view.AdminView.validate(rawView, existing.getFields()));
        definitionRepository.save(existing);
        log.info("Objeto '{}': vista de gestión inicial aplicada", existing.getCode());
        return true;
    }

    /**
     * Marca el objeto como «por sitio» (aprovisionamiento declarativo). Solo activa: nunca quita el
     * alcance por sitio que alguien puso desde el panel. Devuelve {@code true} si cambió.
     */
    public boolean enableSiteScopeInInstance(UUID instanceId, UUID id) {
        ObjectDefinition existing = definitionRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
        if (existing.isSiteScoped()) {
            return false;
        }
        existing.setSiteScoped(true);
        ObjectDefinition saved = definitionRepository.save(existing);
        if (saved.isPublished()) {
            schemaManager.publishTable(saved);
        }
        log.info("Objeto '{}': registros por sitio activados", saved.getCode());
        if (saved.isPublished()) permissionsChanged(instanceId);
        return true;
    }

    /** ADR-0057 §4: los permisos de los objetos publicados de la instancia cambian (nombre, alcance, alta). */
    private void permissionsChanged(UUID instanceId) {
        if (platformAPI != null && instanceId != null) {
            platformAPI.publishEvent(new DynamicPermissionsChangedEvent(instanceId));
        }
    }

    /** Nombre normalizado con el que se guarda una relación (útil para comprobar si ya existe). */
    public String normalizeRelationshipName(String name, String label) {
        return normalizeCode(name != null && !name.isBlank() ? name : (label != null ? label : ""));
    }

    /** Código normalizado con el que se guarda un objeto. */
    public String normalizeObjectCode(String raw) {
        return normalizeCode(raw != null ? raw : "");
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }

    private void applyPendingRelationships(UUID instanceId, ObjectDefinition publishedDef) {
        List<ObjectRelationship> outgoing = relationshipRepository.findByInstanceIdAndSourceObjectIdOrderByLabelAsc(instanceId, publishedDef.getId());
        for (ObjectRelationship rel : outgoing) {
            if (!Boolean.TRUE.equals(rel.getAppliedToDb())) {
                definitionRepository.findByIdAndInstanceId(rel.getTargetObjectId(), instanceId)
                    .filter(ObjectDefinition::isPublished)
                    .ifPresent(target -> {
                        schemaManager.applyRelationship(rel, publishedDef, target);
                        rel.setAppliedToDb(true);
                        relationshipRepository.save(rel);
                    });
            }
        }
        List<ObjectRelationship> incoming = relationshipRepository.findByInstanceIdAndTargetObjectIdOrderByLabelAsc(instanceId, publishedDef.getId());
        for (ObjectRelationship rel : incoming) {
            if (!Boolean.TRUE.equals(rel.getAppliedToDb())) {
                definitionRepository.findByIdAndInstanceId(rel.getSourceObjectId(), instanceId)
                    .filter(ObjectDefinition::isPublished)
                    .ifPresent(source -> {
                        schemaManager.applyRelationship(rel, source, publishedDef);
                        rel.setAppliedToDb(true);
                        relationshipRepository.save(rel);
                    });
            }
        }
    }

    public List<Map<String, Object>> parseAndValidateFields(String fieldsJson) {
        if (fieldsJson == null || fieldsJson.isBlank()) {
            throw new IllegalArgumentException("El objeto debe definir al menos un campo.");
        }
        try {
            List<Map<String, Object>> rawFields = objectMapper.readValue(
                fieldsJson, new TypeReference<List<Map<String, Object>>>() {}
            );
            if (rawFields == null || rawFields.isEmpty()) {
                throw new IllegalArgumentException("El objeto debe definir al menos un campo.");
            }
            List<Map<String, Object>> normalized = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < rawFields.size(); i++) {
                Map<String, Object> raw = rawFields.get(i);
                if (raw == null) continue;
                String label = raw.get("label") != null ? raw.get("label").toString().trim() : "";
                String name = raw.get("name") != null ? raw.get("name").toString().trim().toLowerCase(Locale.ROOT) : "";
                String type = raw.get("type") != null ? raw.get("type").toString().trim().toLowerCase(Locale.ROOT) : "text";

                if (label.isBlank()) {
                    throw new IllegalArgumentException("El campo #" + (i + 1) + " debe tener una etiqueta.");
                }
                if (name.isBlank()) {
                    name = normalizeCode(label);
                }
                schemaManager.requireSafeColumnName(name);
                if (!seen.add(name)) {
                    throw new IllegalArgumentException("Nombre de campo duplicado: '" + name + "'.");
                }
                if (!ALLOWED_FIELD_TYPES.contains(type)) {
                    throw new IllegalArgumentException("Tipo de campo no soportado: '" + type + "'.");
                }

                Map<String, Object> field = new LinkedHashMap<>();
                field.put("name", name);
                field.put("label", label);
                field.put("type", type);
                field.put("required", Boolean.TRUE.equals(raw.get("required")));
                if (raw.get("placeholder") != null && !raw.get("placeholder").toString().isBlank()) {
                    field.put("placeholder", raw.get("placeholder").toString().trim());
                }
                if (raw.get("helpText") != null && !raw.get("helpText").toString().isBlank()) {
                    field.put("helpText", raw.get("helpText").toString().trim());
                }
                if ("select".equals(type) && raw.get("options") instanceof List<?> opts) {
                    List<String> cleanOpts = opts.stream().filter(Objects::nonNull).map(Object::toString).map(String::trim).filter(s -> !s.isEmpty()).toList();
                    field.put("options", cleanOpts);
                }
                if ("repeatable".equals(type) && raw.get("fields") instanceof List<?> subRaw) {
                    List<Map<String, Object>> subFields = parseRepeatableSubFields(label, subRaw);
                    if (!subFields.isEmpty()) {
                        field.put("fields", subFields);
                    }
                }
                normalized.add(field);
            }
            if (normalized.isEmpty()) {
                throw new IllegalArgumentException("El objeto debe definir al menos un campo válido.");
            }
            return normalized;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON de campos inválido: " + e.getMessage());
        }
    }

    /**
     * Subcampos de un campo {@code repeatable}: viven dentro del JSONB, no son columnas. Solo se
     * conservan {@code name}, {@code label}, {@code type} (no repetible) y {@code options}.
     */
    private List<Map<String, Object>> parseRepeatableSubFields(String parentLabel, List<?> subRaw) {
        List<Map<String, Object>> subFields = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object o : subRaw) {
            if (!(o instanceof Map<?, ?> sub)) continue;
            String subLabel = sub.get("label") != null ? sub.get("label").toString().trim() : "";
            String subName = sub.get("name") != null ? sub.get("name").toString().trim().toLowerCase(Locale.ROOT) : "";
            String subType = sub.get("type") != null ? sub.get("type").toString().trim().toLowerCase(Locale.ROOT) : "text";
            if (subName.isBlank()) {
                subName = normalizeCode(subLabel);
            }
            if (subName.isBlank() || !ObjectSchemaManager.SAFE_IDENTIFIER.matcher(subName).matches()) {
                throw new IllegalArgumentException("Subcampo inválido en '" + parentLabel + "': '" + subName + "'.");
            }
            if (!seen.add(subName)) {
                throw new IllegalArgumentException("Subcampo duplicado en '" + parentLabel + "': '" + subName + "'.");
            }
            if ("repeatable".equals(subType) || !ALLOWED_FIELD_TYPES.contains(subType)) {
                throw new IllegalArgumentException("Tipo de subcampo no soportado en '" + parentLabel + "': '" + subType + "'.");
            }
            Map<String, Object> clean = new LinkedHashMap<>();
            clean.put("name", subName);
            clean.put("label", subLabel.isBlank() ? subName : subLabel);
            clean.put("type", subType);
            if (sub.get("options") instanceof List<?> opts) {
                clean.put("options", opts.stream().filter(Objects::nonNull).map(Object::toString).map(String::trim).filter(x -> !x.isEmpty()).toList());
            }
            subFields.add(clean);
        }
        return subFields;
    }

    private String normalizeCode(String raw) {
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String clean = ascii.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
        if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
            clean = "obj_" + clean;
        }
        return clean.length() > 40 ? clean.substring(0, 40) : clean;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
