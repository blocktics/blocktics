package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.CmsComponent;
import io.blocktics.apps.cms.dto.CmsComponentDto;
import io.blocktics.apps.cms.repository.CmsComponentRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class CmsComponentService {

    private static final Logger log = LoggerFactory.getLogger(CmsComponentService.class);

    private final CmsComponentRepository componentRepository;
    private final PlatformAPI platformAPI;

    public CmsComponentService(CmsComponentRepository componentRepository, PlatformAPI platformAPI) {
        this.componentRepository = componentRepository;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<CmsComponentDto> findByInstance(UUID instanceId) {
        return componentRepository.findByInstanceIdOrderByNameAsc(requireCurrentInstance(instanceId))
            .stream().map(CmsComponentDto::from).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Optional<CmsComponentDto> findById(UUID id) {
        return componentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(CmsComponentDto::from);
    }

    public CmsComponentDto create(CmsComponentDto dto) {
        if (dto.getCode() == null || dto.getCode().isBlank()) {
            throw new IllegalArgumentException("El código del componente es requerido");
        }
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre del componente es requerido");
        }
        if (componentRepository.existsByCode(dto.getCode().trim().toLowerCase())) {
            throw new IllegalArgumentException("Ya existe un componente con el código: " + dto.getCode());
        }

        CmsComponent component = new CmsComponent();
        dto.setInstanceId(currentInstanceId());
        applyDto(component, dto);
        CmsComponent saved = componentRepository.save(component);
        log.info("Componente creado: {} ({})", saved.getName(), saved.getCode());
        return CmsComponentDto.from(saved);
    }

    public Optional<CmsComponentDto> update(UUID id, CmsComponentDto dto) {
        return componentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(component -> {
            applyDto(component, dto);
            CmsComponent saved = componentRepository.save(component);
            log.info("Componente actualizado: {}", saved.getId());
            return CmsComponentDto.from(saved);
        });
    }

    public Optional<CmsComponentDto> toggleEnabled(UUID id) {
        return componentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(component -> {
            if (Boolean.TRUE.equals(component.isRequired())) {
                throw new IllegalStateException("No se puede deshabilitar un componente requerido");
            }
            if (Boolean.TRUE.equals(component.isEnabled())) {
                component.disable();
            } else {
                component.enable();
            }
            return CmsComponentDto.from(componentRepository.save(component));
        });
    }

    public boolean delete(UUID id) {
        return componentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(component -> {
            if (Boolean.TRUE.equals(component.isRequired())) {
                throw new IllegalStateException("No se puede eliminar un componente requerido");
            }
            componentRepository.delete(component);
            log.info("Componente eliminado: {}", id);
            return true;
        }).orElse(false);
    }

    private void applyDto(CmsComponent component, CmsComponentDto dto) {
        if (component.getInstanceId() == null) component.setInstanceId(currentInstanceId());
        if (dto.getCode() != null)    component.setCode(dto.getCode().trim().toLowerCase());
        if (dto.getName() != null)    component.setName(dto.getName().trim());
        if (dto.getDescription() != null) component.setDescription(dto.getDescription());
        if (dto.getCategory() != null)    component.setCategory(dto.getCategory());
        if (dto.getComponentVersion() != null) component.setComponentVersion(dto.getComponentVersion());
        if (dto.getEnabled() != null)  component.setEnabled(dto.getEnabled());
        if (dto.getRequired() != null) component.setRequired(dto.getRequired());
        if (dto.getConfig() != null)   component.setConfig(dto.getConfig());

        if (dto.getType() != null && !dto.getType().isBlank()) {
            try {
                component.setType(CmsComponent.ComponentType.valueOf(dto.getType()));
            } catch (IllegalArgumentException e) {
                component.setType(CmsComponent.ComponentType.MODULE);
            }
        } else if (component.getType() == null) {
            component.setType(CmsComponent.ComponentType.MODULE);
        }
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private UUID requireCurrentInstance(UUID requestedInstanceId) {
        UUID current = currentInstanceId();
        if (!current.equals(requestedInstanceId)) {
            throw new IllegalArgumentException("El tenant solicitado no coincide con el tenant autenticado");
        }
        return current;
    }
}
