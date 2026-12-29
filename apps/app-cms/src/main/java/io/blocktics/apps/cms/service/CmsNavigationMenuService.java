package io.blocktics.apps.cms.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.blocktics.apps.cms.domain.CmsNavigationMenu;
import io.blocktics.apps.cms.repository.CmsNavigationMenuRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class CmsNavigationMenuService {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MenuItemSpec(
            String label,
            String url,
            String pageSlug,
            Boolean openInNewTab,
            List<MenuItemSpec> children
    ) {}

    private final CmsNavigationMenuRepository repository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    public CmsNavigationMenuService(CmsNavigationMenuRepository repository, PlatformAPI platformAPI) {
        this.repository = repository;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<CmsNavigationMenu> findAll() {
        return repository.findByInstanceIdOrderByNameAsc(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Optional<CmsNavigationMenu> findById(UUID id) {
        return repository.findByIdAndInstanceId(id, currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Optional<CmsNavigationMenu> findActiveByCode(UUID instanceId, UUID siteId, String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        List<CmsNavigationMenu> found = repository.findActiveByCodeForSite(instanceId, siteId, code.trim().toLowerCase());
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    }

    public List<MenuItemSpec> parseItems(String itemsJson) {
        if (itemsJson == null || itemsJson.isBlank()) return List.of();
        try {
            return objectMapper.readValue(itemsJson, new TypeReference<List<MenuItemSpec>>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON de ítems de menú inválido: " + e.getMessage(), e);
        }
    }

    public CmsNavigationMenu create(CmsNavigationMenu input) {
        UUID instanceId = currentInstanceId();
        String code = normalizeCode(input.getCode() != null && !input.getCode().isBlank() ? input.getCode() : input.getName());
        if (repository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe un menú con el código '" + code + "'");
        }
        String formatted = validateAndFormatJson(input.getItemsJson());

        CmsNavigationMenu entity = new CmsNavigationMenu();
        entity.setInstanceId(instanceId);
        entity.setSiteId(input.getSiteId());
        entity.setCode(code);
        entity.setName(input.getName().trim());
        entity.setDescription(input.getDescription());
        entity.setItemsJson(formatted);
        entity.setIsActive(input.getIsActive() == null || input.getIsActive());
        return repository.save(entity);
    }

    public Optional<CmsNavigationMenu> update(UUID id, CmsNavigationMenu updated) {
        UUID instanceId = currentInstanceId();
        return repository.findByIdAndInstanceId(id, instanceId).map(existing -> {
            String newCode = normalizeCode(updated.getCode() != null && !updated.getCode().isBlank() ? updated.getCode() : existing.getCode());
            if (!newCode.equals(existing.getCode()) && repository.existsByInstanceIdAndCode(instanceId, newCode)) {
                throw new IllegalArgumentException("Ya existe otro menú con el código '" + newCode + "'");
            }
            existing.setSiteId(updated.getSiteId());
            existing.setCode(newCode);
            existing.setName(updated.getName().trim());
            existing.setDescription(updated.getDescription());
            existing.setItemsJson(validateAndFormatJson(updated.getItemsJson()));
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

    private String validateAndFormatJson(String raw) {
        List<MenuItemSpec> items = parseItems(raw == null || raw.isBlank() ? "[]" : raw);
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception e) {
            throw new IllegalArgumentException("No se pudo serializar el menú: " + e.getMessage(), e);
        }
    }

    private String normalizeCode(String raw) {
        String norm = Normalizer.normalize(raw == null ? "menu" : raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return norm.isBlank() ? "menu-" + UUID.randomUUID().toString().substring(0, 6) : norm;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
