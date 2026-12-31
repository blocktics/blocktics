package io.blocktics.apps.cms.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.dto.ContentDto;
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
import java.util.regex.Pattern;

/**
 * Servicio de gestión de Estructuras de Contenido Web (esquemas JSON construidos con drag & drop).
 */
@Service
@Transactional
public class ContentStructureService {

    private static final Logger log = LoggerFactory.getLogger(ContentStructureService.class);

    public static final String DEFAULT_STRUCTURE_CODE = "contenido-basico";
    public static final String DEFAULT_TEMPLATE_CODE = "contenido-basico-default";

    public static final Set<String> ALLOWED_FIELD_TYPES = Set.of(
        "text", "email", "phone", "textarea", "richtext", "number", "date", "boolean", "select", "image", "file", "repeatable"
    );

    public record DefaultStructurePair(ContentStructure structure, ContentTemplate template) {}

    private static final Pattern VALID_FIELD_NAME = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]{0,63}$");

    private final ContentStructureRepository structureRepository;
    private final ContentTemplateRepository templateRepository;
    private final ContentRepository contentRepository;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ContentStructureService(ContentStructureRepository structureRepository,
                                   ContentTemplateRepository templateRepository,
                                   ContentRepository contentRepository,
                                   SiteRepository siteRepository,
                                   PlatformAPI platformAPI) {
        this.structureRepository = structureRepository;
        this.templateRepository = templateRepository;
        this.contentRepository = contentRepository;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<ContentStructure> findAll() {
        return structureRepository.findByInstanceIdOrderByNameAsc(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<ContentStructure> findActive() {
        return structureRepository.findByInstanceIdAndIsActiveTrueOrderByNameAsc(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<ContentStructure> findActiveForSite(UUID siteId) {
        UUID instanceId = currentInstanceId();
        if (siteId == null) {
            return structureRepository.findByInstanceIdAndSiteIdIsNullAndIsActiveTrueOrderByNameAsc(instanceId);
        }
        return structureRepository.findActiveForSiteIncludingGlobal(instanceId, siteId);
    }

    @Transactional(readOnly = true)
    public List<ContentStructure> findForScope(UUID siteId, boolean globalOnly) {
        UUID instanceId = currentInstanceId();
        if (globalOnly || siteId == null) {
            return structureRepository.findByInstanceIdAndSiteIdIsNullOrderByNameAsc(instanceId);
        }
        return structureRepository.findForSiteIncludingGlobal(instanceId, siteId);
    }

    @Transactional(readOnly = true)
    public Optional<ContentStructure> findById(UUID id) {
        return structureRepository.findByIdAndInstanceId(id, currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Map<UUID, Long> countTemplatesByStructure(List<ContentStructure> structures) {
        UUID instanceId = currentInstanceId();
        Map<UUID, Long> counts = new HashMap<>();
        for (ContentStructure s : structures) {
            counts.put(s.getId(), templateRepository.countByStructureIdAndInstanceId(s.getId(), instanceId));
        }
        return counts;
    }

    @Transactional(readOnly = true)
    public Map<UUID, Long> countContentsByStructure(List<ContentStructure> structures) {
        UUID instanceId = currentInstanceId();
        Map<UUID, Long> counts = new HashMap<>();
        for (ContentStructure s : structures) {
            counts.put(s.getId(), contentRepository.countByStructureIdAndInstanceId(s.getId(), instanceId));
        }
        return counts;
    }

    public ContentStructure create(ContentStructure form, String fieldsJson) {
        UUID instanceId = currentInstanceId();
        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre de la estructura es obligatorio.");
        }
        if (form.getSiteId() != null && siteRepository.findByIdAndInstanceId(form.getSiteId(), instanceId).isEmpty()) {
            throw new IllegalArgumentException("El sitio seleccionado no pertenece al tenant actual.");
        }

        String code = normalizeCode(form.getCode() != null && !form.getCode().isBlank() ? form.getCode() : form.getName());
        boolean exists = form.getSiteId() == null
            ? structureRepository.existsByInstanceIdAndSiteIdIsNullAndCode(instanceId, code)
            : structureRepository.existsByInstanceIdAndSiteIdAndCode(instanceId, form.getSiteId(), code);
        if (exists) {
            throw new IllegalArgumentException("Ya existe una estructura con el código '" + code + "' en ese ámbito.");
        }

        List<Map<String, Object>> normalizedFields = parseAndValidateFields(fieldsJson);

        ContentStructure entity = new ContentStructure();
        entity.setInstanceId(instanceId);
        entity.setSiteId(form.getSiteId());
        entity.setName(form.getName().trim());
        entity.setCode(code);
        entity.setDescription(form.getDescription());
        entity.setFields(normalizedFields);
        entity.setIsActive(form.getIsActive() == null || form.getIsActive());

        ContentStructure saved = structureRepository.save(entity);
        log.info("Estructura de contenido creada: {} ({})", saved.getCode(), saved.getId());
        return saved;
    }

    public ContentStructure update(UUID id, ContentStructure form, String fieldsJson) {
        UUID instanceId = currentInstanceId();
        ContentStructure existing = structureRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Estructura no encontrada."));

        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre de la estructura es obligatorio.");
        }
        if (form.getSiteId() != null && siteRepository.findByIdAndInstanceId(form.getSiteId(), instanceId).isEmpty()) {
            throw new IllegalArgumentException("El sitio seleccionado no pertenece al tenant actual.");
        }

        String code = normalizeCode(form.getCode() != null && !form.getCode().isBlank() ? form.getCode() : existing.getCode());
        boolean scopeOrCodeChanged = !code.equals(existing.getCode()) || !Objects.equals(form.getSiteId(), existing.getSiteId());
        if (scopeOrCodeChanged) {
            boolean exists = form.getSiteId() == null
                ? structureRepository.existsByInstanceIdAndSiteIdIsNullAndCode(instanceId, code)
                : structureRepository.existsByInstanceIdAndSiteIdAndCode(instanceId, form.getSiteId(), code);
            if (exists) {
                throw new IllegalArgumentException("Ya existe otra estructura con el código '" + code + "' en ese ámbito.");
            }
        }

        List<Map<String, Object>> normalizedFields = parseAndValidateFields(fieldsJson);

        existing.setName(form.getName().trim());
        existing.setCode(code);
        existing.setSiteId(form.getSiteId());
        existing.setDescription(form.getDescription());
        existing.setFields(normalizedFields);
        existing.setIsActive(form.getIsActive() != null && form.getIsActive());

        ContentStructure saved = structureRepository.save(existing);
        log.info("Estructura de contenido actualizada: {} ({})", saved.getCode(), saved.getId());
        return saved;
    }

    public void delete(UUID id) {
        UUID instanceId = currentInstanceId();
        ContentStructure existing = structureRepository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Estructura no encontrada."));

        long templateCount = templateRepository.countByStructureIdAndInstanceId(id, instanceId);
        if (templateCount > 0) {
            throw new IllegalStateException(
                "No se puede eliminar la estructura porque tiene " + templateCount + " plantilla(s) asociada(s). Elimina primero sus plantillas."
            );
        }
        long contentCount = contentRepository.countByStructureIdAndInstanceId(id, instanceId);
        if (contentCount > 0) {
            throw new IllegalStateException(
                "No se puede eliminar la estructura porque está siendo usada por " + contentCount + " contenido(s)."
            );
        }

        structureRepository.delete(existing);
        log.info("Estructura de contenido eliminada: {} ({})", existing.getCode(), id);
    }

    // ── Validación de Esquema JSON ──────────────────────────────────────────

    public List<Map<String, Object>> parseAndValidateFields(String fieldsJson) {
        if (fieldsJson == null || fieldsJson.isBlank()) {
            throw new IllegalArgumentException("La estructura debe definir al menos un campo en formato JSON.");
        }
        try {
            List<Map<String, Object>> rawFields = objectMapper.readValue(
                fieldsJson, new TypeReference<List<Map<String, Object>>>() {}
            );
            return validateFieldList(rawFields, false);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("El JSON de campos de la estructura no es válido: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> validateFieldList(List<Map<String, Object>> rawFields, boolean isNested) {
        if (rawFields == null || rawFields.isEmpty()) {
            throw new IllegalArgumentException(isNested
                ? "Un grupo repetible debe contener al menos un subcampo."
                : "La estructura debe contener al menos un campo.");
        }

        List<Map<String, Object>> normalized = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();

        for (int i = 0; i < rawFields.size(); i++) {
            Map<String, Object> raw = rawFields.get(i);
            if (raw == null) continue;

            String name = stringVal(raw.get("name")).trim();
            String label = stringVal(raw.get("label")).trim();
            String type = stringVal(raw.get("type")).trim().toLowerCase(Locale.ROOT);

            if (label.isBlank()) {
                throw new IllegalArgumentException("El campo #" + (i + 1) + " debe tener una etiqueta (label).");
            }
            if (name.isBlank()) {
                name = normalizeFieldName(label);
            }
            if (!VALID_FIELD_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(
                    "El nombre de variable '" + name + "' no es válido. Usa letras, números y guiones bajos, comenzando por letra o '_'."
                );
            }
            if (!seenNames.add(name)) {
                throw new IllegalArgumentException("Nombre de campo duplicado: '" + name + "'.");
            }
            if (!ALLOWED_FIELD_TYPES.contains(type)) {
                throw new IllegalArgumentException("Tipo de campo no soportado: '" + type + "'.");
            }
            if (isNested && "repeatable".equals(type)) {
                throw new IllegalArgumentException("No se permiten grupos repetibles anidados dentro de otro grupo repetible ('" + name + "').");
            }

            Map<String, Object> field = new LinkedHashMap<>();
            field.put("name", name);
            field.put("label", label);
            field.put("type", type);
            field.put("required", Boolean.TRUE.equals(raw.get("required")));

            String placeholder = stringVal(raw.get("placeholder")).trim();
            if (!placeholder.isEmpty()) field.put("placeholder", placeholder);

            String helpText = stringVal(raw.get("helpText")).trim();
            if (!helpText.isEmpty()) field.put("helpText", helpText);

            if (raw.get("defaultValue") != null && !stringVal(raw.get("defaultValue")).isEmpty()) {
                field.put("defaultValue", raw.get("defaultValue"));
            }

            if ("select".equals(type)) {
                List<String> options = extractStringList(raw.get("options"));
                if (options.isEmpty()) {
                    throw new IllegalArgumentException("El campo de selección '" + label + "' debe incluir al menos una opción.");
                }
                field.put("options", options);
            }

            if ("repeatable".equals(type)) {
                Object subRaw = raw.get("fields");
                if (!(subRaw instanceof List<?> subList)) {
                    throw new IllegalArgumentException("El grupo repetible '" + label + "' debe definir subcampos.");
                }
                List<Map<String, Object>> subFields = new ArrayList<>();
                for (Object item : subList) {
                    if (item instanceof Map<?, ?> m) {
                        subFields.add((Map<String, Object>) m);
                    }
                }
                field.put("fields", validateFieldList(subFields, true));
            }

            normalized.add(field);
        }

        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("La estructura debe contener al menos un campo válido.");
        }
        return normalized;
    }

    // ── Validación de Datos de Contenido contra Estructura ──────────────────

    @SuppressWarnings("unchecked")
    public Map<String, Object> validateAndNormalizeData(ContentStructure structure, Map<String, Object> inputData) {
        Map<String, Object> safeInput = inputData != null ? inputData : Collections.emptyMap();
        return validateDataAgainstFields(structure.getFields(), safeInput);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> validateDataAgainstFields(List<Map<String, Object>> fields, Map<String, Object> input) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (fields == null) return result;

        for (Map<String, Object> field : fields) {
            String name = stringVal(field.get("name"));
            String label = stringVal(field.get("label"));
            String type = stringVal(field.get("type"));
            boolean required = Boolean.TRUE.equals(field.get("required"));
            Object rawVal = input.get(name);

            if ("boolean".equals(type)) {
                boolean boolVal = Boolean.TRUE.equals(rawVal)
                    || (rawVal instanceof String s && ("true".equalsIgnoreCase(s) || "1".equals(s) || "on".equalsIgnoreCase(s)));
                result.put(name, boolVal);
                continue;
            }

            if ("repeatable".equals(type)) {
                List<Map<String, Object>> subDefs = (List<Map<String, Object>>) field.get("fields");
                List<Map<String, Object>> normalizedItems = new ArrayList<>();
                if (rawVal instanceof List<?> rawList) {
                    for (Object item : rawList) {
                        if (item instanceof Map<?, ?> itemMap) {
                            normalizedItems.add(validateDataAgainstFields(subDefs, (Map<String, Object>) itemMap));
                        }
                    }
                }
                if (required && normalizedItems.isEmpty()) {
                    throw new IllegalArgumentException("El grupo '" + label + "' requiere al menos un elemento.");
                }
                result.put(name, normalizedItems);
                continue;
            }

            String strVal = rawVal != null ? rawVal.toString().trim() : "";
            if (required && strVal.isEmpty()) {
                throw new IllegalArgumentException("El campo obligatorio '" + label + "' no puede estar vacío.");
            }

            if ("number".equals(type)) {
                if (!strVal.isEmpty()) {
                    try {
                        result.put(name, strVal.contains(".") ? Double.parseDouble(strVal) : Long.parseLong(strVal));
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("El campo '" + label + "' debe ser un número válido.");
                    }
                } else {
                    result.put(name, "");
                }
            } else {
                result.put(name, rawVal != null ? rawVal.toString() : "");
            }
        }
        return result;
    }

    // ── Helpers para Plantillas (Vista previa y plantilla inicial) ──────────

    @SuppressWarnings("unchecked")
    public Map<String, Object> generateSampleData(ContentStructure structure) {
        Map<String, Object> sample = new LinkedHashMap<>();
        if (structure == null || structure.getFields() == null) return sample;

        for (Map<String, Object> field : structure.getFields()) {
            String name = stringVal(field.get("name"));
            String label = stringVal(field.get("label"));
            String type = stringVal(field.get("type"));

            switch (type) {
                case "text" -> sample.put(name, "Ejemplo de " + label);
                case "email" -> sample.put(name, "contacto@ejemplo.com");
                case "phone" -> sample.put(name, "+57 300 123 4567");
                case "textarea" -> sample.put(name, "Texto descriptivo de ejemplo para el campo " + label + ".");
                case "richtext" -> sample.put(name, "<p>Contenido <strong>enriquecido</strong> de ejemplo para <em>" + label + "</em>.</p>");
                case "number" -> sample.put(name, 42);
                case "date" -> sample.put(name, "2026-12-10");
                case "boolean" -> sample.put(name, true);
                case "select" -> {
                    List<String> opts = extractStringList(field.get("options"));
                    sample.put(name, opts.isEmpty() ? "Opción 1" : opts.get(0));
                }
                case "image" -> sample.put(name, "https://placehold.co/800x400/e2e8f0/475569?text=" + label.replace(" ", "+"));
                case "file" -> sample.put(name, "https://ejemplo.com/documentos/archivo.pdf");
                case "repeatable" -> {
                    List<Map<String, Object>> subDefs = (List<Map<String, Object>>) field.get("fields");
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (int idx = 1; idx <= 2; idx++) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        if (subDefs != null) {
                            for (Map<String, Object> sub : subDefs) {
                                String subName = stringVal(sub.get("name"));
                                String subLabel = stringVal(sub.get("label"));
                                String subType = stringVal(sub.get("type"));
                                item.put(subName, sampleScalarValue(subType, subLabel + " " + idx, sub.get("options")));
                            }
                        }
                        items.add(item);
                    }
                    sample.put(name, items);
                }
                default -> sample.put(name, "Valor de " + label);
            }
        }
        return sample;
    }

    @SuppressWarnings("unchecked")
    public String generateStarterTemplate(ContentStructure structure) {
        StringBuilder sb = new StringBuilder();
        sb.append("<article class=\"space-y-6\">\n");
        if (structure != null && structure.getFields() != null) {
            for (Map<String, Object> field : structure.getFields()) {
                String name = stringVal(field.get("name"));
                String label = stringVal(field.get("label"));
                String type = stringVal(field.get("type"));

                switch (type) {
                    case "image" -> sb.append("  {{#if ").append(name).append("}}\n")
                        .append("  <img src=\"{{").append(name).append("}}\" alt=\"").append(label).append("\" class=\"w-full rounded-xl object-cover max-h-96\">\n")
                        .append("  {{/if}}\n");
                    case "file" -> sb.append("  {{#if ").append(name).append("}}\n")
                        .append("  <a href=\"{{").append(name).append("}}\" target=\"_blank\" class=\"inline-flex items-center gap-1.5 text-sm font-medium text-indigo-600 hover:underline\">📎 ").append(label).append("</a>\n")
                        .append("  {{/if}}\n");
                    case "richtext" -> sb.append("  <div class=\"prose prose-slate max-w-none\">\n")
                        .append("    {{{").append(name).append("}}}\n")
                        .append("  </div>\n");
                    case "boolean" -> sb.append("  {{#if ").append(name).append("}}\n")
                        .append("  <span class=\"inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium bg-emerald-50 text-emerald-700\">")
                        .append(label).append("</span>\n")
                        .append("  {{/if}}\n");
                    case "repeatable" -> {
                        sb.append("  <div class=\"grid grid-cols-1 md:grid-cols-2 gap-4\">\n")
                          .append("    {{#each ").append(name).append("}}\n")
                          .append("    <div class=\"p-4 rounded-xl border border-slate-200 bg-white space-y-2\">\n");
                        List<Map<String, Object>> subDefs = (List<Map<String, Object>>) field.get("fields");
                        if (subDefs != null) {
                            for (Map<String, Object> sub : subDefs) {
                                String subName = stringVal(sub.get("name"));
                                String subLabel = stringVal(sub.get("label"));
                                String subType = stringVal(sub.get("type"));
                                if ("image".equals(subType)) {
                                    sb.append("      {{#if ").append(subName).append("}}<img src=\"{{").append(subName).append("}}\" alt=\"").append(subLabel).append("\" class=\"w-full h-40 object-cover rounded-lg\">{{/if}}\n");
                                } else if ("richtext".equals(subType)) {
                                    sb.append("      <div class=\"prose prose-sm\">{{{").append(subName).append("}}}</div>\n");
                                } else {
                                    sb.append("      <p class=\"text-sm text-slate-700\"><strong>").append(subLabel).append(":</strong> {{").append(subName).append("}}</p>\n");
                                }
                            }
                        }
                        sb.append("    </div>\n")
                          .append("    {{/each}}\n")
                          .append("  </div>\n");
                    }
                    case "textarea" -> sb.append("  <p class=\"text-slate-600 leading-relaxed\">{{").append(name).append("}}</p>\n");
                    default -> sb.append("  <div>\n")
                        .append("    <span class=\"text-xs font-semibold uppercase tracking-wider text-slate-400\">").append(label).append("</span>\n")
                        .append("    <p class=\"text-lg font-semibold text-slate-900\">{{").append(name).append("}}</p>\n")
                        .append("  </div>\n");
                }
            }
        }
        sb.append("</article>");
        return sb.toString();
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Object sampleScalarValue(String type, String label, Object optionsObj) {
        return switch (type) {
            case "number" -> 10;
            case "date" -> "2026-12-10";
            case "boolean" -> true;
            case "richtext" -> "<p>Detalle de <strong>" + label + "</strong></p>";
            case "image" -> "https://placehold.co/600x300/e2e8f0/475569?text=" + label.replace(" ", "+");
            case "select" -> {
                List<String> opts = extractStringList(optionsObj);
                yield opts.isEmpty() ? "Opción 1" : opts.get(0);
            }
            default -> "Ejemplo " + label;
        };
    }

    private List<String> extractStringList(Object raw) {
        List<String> list = new ArrayList<>();
        if (raw instanceof List<?> items) {
            for (Object item : items) {
                if (item != null && !item.toString().isBlank()) {
                    list.add(item.toString().trim());
                }
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            for (String part : s.split("[\\n,]")) {
                if (!part.isBlank()) list.add(part.trim());
            }
        }
        return list;
    }

    private String stringVal(Object obj) {
        return obj == null ? "" : obj.toString();
    }

    private String normalizeFieldName(String label) {
        String ascii = Normalizer.normalize(label, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String clean = ascii.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
        if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
            clean = "campo_" + clean;
        }
        return clean.length() > 60 ? clean.substring(0, 60) : clean;
    }

    private String normalizeCode(String raw) {
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String clean = ascii.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
        return clean.isEmpty() ? "estructura-" + UUID.randomUUID().toString().substring(0, 6) : clean;
    }

    /**
     * Prepara para editar un contenido anterior a las estructuras: le asigna «Contenido Básico» y pasa a sus campos el
     * título, el resumen y el cuerpo. No guarda el contenido.
     */
    public ContentDto withStructure(ContentDto content) {
        if (content.getStructureId() != null) return content;
        DefaultStructurePair basic = ensureDefaultStructureAndTemplate();
        content.setStructureId(basic.structure().getId());
        content.setTemplateId(basic.template().getId());
        if (content.getData() == null || content.getData().isEmpty()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("titulo", content.getTitle() != null ? content.getTitle() : "");
            data.put("descripcion", content.getExcerpt() != null ? content.getExcerpt() : "");
            data.put("contenido_html", content.getBody() != null ? content.getBody() : "");
            content.setData(data);
        }
        return content;
    }

    public DefaultStructurePair ensureDefaultStructureAndTemplate() {
        return ensureDefaultStructureAndTemplate(currentInstanceId());
    }

    /**
     * Garantiza que la instancia cuente con la Estructura Global por defecto ("Contenido Básico":
     * Título, Descripción optativa y Contenido HTML) y su Plantilla predeterminada.
     */
    public DefaultStructurePair ensureDefaultStructureAndTemplate(UUID instanceId) {
        ContentStructure structure = structureRepository.findByInstanceIdAndCode(instanceId, DEFAULT_STRUCTURE_CODE)
            .orElseGet(() -> {
                ContentStructure s = new ContentStructure();
                s.setInstanceId(instanceId);
                s.setSiteId(null);
                s.setName("Contenido Básico");
                s.setCode(DEFAULT_STRUCTURE_CODE);
                s.setDescription("Estructura global por defecto con Título, Descripción (optativa) y Contenido HTML.");
                s.setFields(defaultBasicFields());
                s.setIsActive(true);
                return structureRepository.save(s);
            });

        ContentTemplate template = ensureTemplateForStructure(
            instanceId,
            structure,
            DEFAULT_TEMPLATE_CODE,
            "Contenido Básico — Predeterminada",
            "Plantilla global por defecto para la estructura Contenido Básico.",
            defaultBasicTemplateBody()
        );
        return new DefaultStructurePair(structure, template);
    }

    /**
     * Garantiza que la instancia cuente con todas las Estructuras y Plantillas globales integradas:
     * "Contenido Básico" + las 6 estructuras editoriales (Hero, Bento de Beneficios, Sección Destacada,
     * Planes y Comparativa, Preguntas Frecuentes y Tarjeta de Contacto).
     */
    public Map<String, DefaultStructurePair> ensureBuiltInStructuresAndTemplates(UUID instanceId) {
        return ensureBuiltInStructuresAndTemplates(instanceId, false);
    }

    public Map<String, DefaultStructurePair> ensureBuiltInStructuresAndTemplates(UUID instanceId, boolean refreshBuiltInTemplates) {
        Map<String, DefaultStructurePair> result = new LinkedHashMap<>();
        DefaultStructurePair basic = ensureDefaultStructureAndTemplate(instanceId);
        result.put(basic.structure().getCode(), basic);

        for (BuiltInContentCatalog.BuiltInStructureSpec spec : BuiltInContentCatalog.editorialStructures()) {
            ContentStructure structure = structureRepository.findByInstanceIdAndCode(instanceId, spec.code())
                .orElseGet(() -> {
                    ContentStructure s = new ContentStructure();
                    s.setInstanceId(instanceId);
                    s.setSiteId(null);
                    s.setName(spec.name());
                    s.setCode(spec.code());
                    s.setDescription(spec.description());
                    s.setFields(spec.fields());
                    s.setIsActive(true);
                    return structureRepository.save(s);
                });

            ContentTemplate template = ensureTemplateForStructure(
                instanceId,
                structure,
                spec.templateCode(),
                spec.templateName(),
                spec.templateDescription(),
                spec.templateBody(),
                refreshBuiltInTemplates
            );
            result.put(structure.getCode(), new DefaultStructurePair(structure, template));
        }
        return result;
    }

    private ContentTemplate ensureTemplateForStructure(UUID instanceId,
                                                       ContentStructure structure,
                                                       String templateCode,
                                                       String templateName,
                                                       String templateDescription,
                                                       String templateBody) {
        return ensureTemplateForStructure(instanceId, structure, templateCode, templateName, templateDescription, templateBody, false);
    }

    private ContentTemplate ensureTemplateForStructure(UUID instanceId,
                                                       ContentStructure structure,
                                                       String templateCode,
                                                       String templateName,
                                                       String templateDescription,
                                                       String templateBody,
                                                       boolean refreshBuiltInTemplates) {
        List<ContentTemplate> defaults = templateRepository.findDefaultForStructure(instanceId, structure.getId(), null);
        if (!defaults.isEmpty()) {
            ContentTemplate current = defaults.get(0);
            if (refreshBuiltInTemplates && templateCode.equalsIgnoreCase(current.getCode())) {
                current.setTemplateBody(templateBody);
                current.setDescription(templateDescription);
                return templateRepository.save(current);
            }
            return current;
        }
        List<ContentTemplate> existing = templateRepository
            .findByInstanceIdAndStructureIdAndIsActiveTrueOrderByIsDefaultDescNameAsc(instanceId, structure.getId());
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        ContentTemplate t = new ContentTemplate();
        t.setInstanceId(instanceId);
        t.setSiteId(null);
        t.setStructureId(structure.getId());
        t.setName(templateName);
        t.setCode(templateCode);
        t.setDescription(templateDescription);
        t.setTemplateBody(templateBody);
        t.setIsDefault(true);
        t.setIsActive(true);
        return templateRepository.save(t);
    }

    public static List<Map<String, Object>> defaultBasicFields() {
        Map<String, Object> fTitle = new LinkedHashMap<>();
        fTitle.put("name", "titulo");
        fTitle.put("label", "Título");
        fTitle.put("type", "text");
        fTitle.put("required", true);
        fTitle.put("placeholder", "Título principal del contenido");

        Map<String, Object> fDesc = new LinkedHashMap<>();
        fDesc.put("name", "descripcion");
        fDesc.put("label", "Descripción");
        fDesc.put("type", "textarea");
        fDesc.put("required", false);
        fDesc.put("placeholder", "Descripción breve (opcional)");

        Map<String, Object> fHtml = new LinkedHashMap<>();
        fHtml.put("name", "contenido_html");
        fHtml.put("label", "Contenido HTML");
        fHtml.put("type", "richtext");
        fHtml.put("required", true);
        fHtml.put("placeholder", "Contenido principal en HTML");

        return List.of(fTitle, fDesc, fHtml);
    }

    public static String defaultBasicTemplateBody() {
        return """
            <article class="space-y-4">
              <h2 class="text-2xl font-bold text-slate-900">{{titulo}}</h2>
              {{#if descripcion}}
              <p class="text-base text-slate-600 italic border-l-4 border-indigo-500 pl-4 py-1">{{descripcion}}</p>
              {{/if}}
              <div class="prose prose-slate max-w-none">
                {{{contenido_html}}}
              </div>
            </article>""";
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
