# ADR-0023: Sistema de Auditoría y Seguimiento

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema robusto de auditoría y seguimiento para rastrear cambios, accesos y operaciones del sistema. Esto es crítico para seguridad, cumplimiento y debugging.

Requisitos:
- Auditoría de cambios en entidades principales
- Seguimiento de accesos y operaciones
- Logs estructurados y consultables
- Retención de auditoría
- Búsqueda y análisis de auditoría

## Decisión

Implementar **sistema de auditoría y seguimiento** con logs estructurados, búsqueda optimizada y retención configurable.

### Sistema de Auditoría

#### 1. Tabla de Auditoría

```sql
CREATE TABLE audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    user_id UUID, -- Usuario que realizó la acción
    session_id VARCHAR(255), -- ID de sesión
    action_type VARCHAR(100) NOT NULL, -- CREATE, UPDATE, DELETE, READ, LOGIN, LOGOUT, etc.
    entity_type VARCHAR(100) NOT NULL, -- CONTENT, PAGE, CONFIGURATION, THEME, etc.
    entity_id UUID, -- ID de la entidad afectada
    old_value JSONB, -- Valor anterior (para UPDATE)
    new_value JSONB, -- Valor nuevo (para CREATE/UPDATE)
    changes JSONB, -- Cambios específicos
    ip_address VARCHAR(45), -- IPv4 o IPv6
    user_agent TEXT, -- User agent del cliente
    request_id VARCHAR(255), -- ID de request para correlación
    response_status INTEGER, -- HTTP status code
    execution_time_ms INTEGER, -- Tiempo de ejecución en ms
    metadata JSONB, -- Metadata adicional
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT audit_logs_action_type_check CHECK (
        action_type IN ('CREATE', 'UPDATE', 'DELETE', 'READ', 'LOGIN', 'LOGOUT', 'EXPORT', 'IMPORT', 'BACKUP', 'RESTORE')
    )
);

CREATE INDEX idx_audit_logs_instance ON audit_logs(instance_id);
CREATE INDEX idx_audit_logs_organization ON audit_logs(organization_id);
CREATE INDEX idx_audit_logs_site ON audit_logs(site_id);
CREATE INDEX idx_audit_logs_user ON audit_logs(user_id);
CREATE INDEX idx_audit_logs_action_type ON audit_logs(action_type);
CREATE INDEX idx_audit_logs_entity_type ON audit_logs(entity_type);
CREATE INDEX idx_audit_logs_entity_id ON audit_logs(entity_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs(created_at);
CREATE INDEX idx_audit_logs_request_id ON audit_logs(request_id);
CREATE INDEX idx_audit_logs_user_action ON audit_logs(user_id, action_type);
CREATE INDEX idx_audit_logs_entity_action ON audit_logs(entity_type, entity_id, action_type);
CREATE INDEX idx_audit_logs_created_at_desc ON audit_logs(created_at DESC);
```

#### 2. Auditoría Automática con Hibernate Envers

```java
@Entity
@Audited
public class Content {
    @Id
    private UUID id;
    
    @Audited
    private String title;
    
    @Audited
    private String body;
    
    // ...
}
```

#### 3. Auditoría Manual

```java
@Service
public class AuditService {
    
    @Autowired
    private AuditLogRepository auditLogRepository;
    
    public void logAction(
            AuditAction action,
            AuditEntity entity,
            UUID userId,
            HttpServletRequest request) {
        
        AuditLog auditLog = new AuditLog();
        auditLog.setActionType(action.getType());
        auditLog.setEntityType(entity.getType());
        auditLog.setEntityId(entity.getId());
        auditLog.setUserId(userId);
        auditLog.setOldValue(entity.getOldValue());
        auditLog.setNewValue(entity.getNewValue());
        auditLog.setChanges(entity.getChanges());
        auditLog.setIpAddress(getClientIpAddress(request));
        auditLog.setUserAgent(request.getHeader("User-Agent"));
        auditLog.setRequestId(getRequestId(request));
        auditLog.setMetadata(entity.getMetadata());
        
        auditLogRepository.save(auditLog);
    }
    
    @Async
    public void logActionAsync(AuditAction action, AuditEntity entity, UUID userId) {
        // Logging asíncrono para no afectar performance
        logAction(action, entity, userId, getCurrentRequest());
    }
}
```

#### 4. Aspecto para Auditoría Automática

```java
@Aspect
@Component
public class AuditAspect {
    
    @Autowired
    private AuditService auditService;
    
    @AfterReturning(
        pointcut = "@annotation(Auditable)",
        returning = "result"
    )
    public void auditAfterReturning(JoinPoint joinPoint, Object result) {
        // Obtener información de la operación
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Auditable auditable = method.getAnnotation(Auditable.class);
        
        // Crear log de auditoría
        AuditAction action = new AuditAction(auditable.actionType());
        AuditEntity entity = extractEntity(joinPoint, result);
        
        auditService.logActionAsync(action, entity, getCurrentUserId());
    }
}
```

### Búsqueda y Análisis

#### 1. API de Búsqueda

```java
@RestController
@RequestMapping("/api/v1/admin/audit")
public class AuditController {
    
    @GetMapping("/search")
    public ResponseEntity<Page<AuditLog>> searchAuditLogs(
            @RequestParam(required = false) UUID instanceId,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(required = false) UUID siteId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) String actionType,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) LocalDateTime startDate,
            @RequestParam(required = false) LocalDateTime endDate,
            @RequestParam(required = false) String ipAddress,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "created_at") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {
        
        // Búsqueda optimizada con índices
        Page<AuditLog> logs = auditService.search(
            instanceId, organizationId, siteId, userId,
            actionType, entityType, entityId,
            startDate, endDate, ipAddress,
            page, size, sortBy, sortDir
        );
        
        return ResponseEntity.ok(logs);
    }
    
    @GetMapping("/stats")
    public ResponseEntity<AuditStats> getAuditStats(
            @RequestParam(required = false) LocalDateTime startDate,
            @RequestParam(required = false) LocalDateTime endDate) {
        
        AuditStats stats = auditService.getStats(startDate, endDate);
        return ResponseEntity.ok(stats);
    }
}
```

#### 2. Búsqueda Optimizada

```java
@Service
public class AuditService {
    
    public Page<AuditLog> search(
            UUID instanceId,
            UUID organizationId,
            UUID siteId,
            UUID userId,
            String actionType,
            String entityType,
            UUID entityId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String ipAddress,
            int page,
            int size,
            String sortBy,
            String sortDir) {
        
        // Usar índices para búsqueda optimizada
        Specification<AuditLog> spec = Specification.where(null);
        
        if (instanceId != null) {
            spec = spec.and((root, query, cb) -> 
                cb.equal(root.get("instanceId"), instanceId));
        }
        
        if (userId != null) {
            spec = spec.and((root, query, cb) -> 
                cb.equal(root.get("userId"), userId));
        }
        
        if (actionType != null) {
            spec = spec.and((root, query, cb) -> 
                cb.equal(root.get("actionType"), actionType));
        }
        
        if (entityType != null && entityId != null) {
            spec = spec.and((root, query, cb) -> 
                cb.and(
                    cb.equal(root.get("entityType"), entityType),
                    cb.equal(root.get("entityId"), entityId)
                ));
        }
        
        if (startDate != null && endDate != null) {
            spec = spec.and((root, query, cb) -> 
                cb.between(root.get("createdAt"), startDate, endDate));
        }
        
        // Ordenamiento
        Sort sort = Sort.by(
            Sort.Direction.fromString(sortDir),
            sortBy
        );
        
        Pageable pageable = PageRequest.of(page, size, sort);
        
        return auditLogRepository.findAll(spec, pageable);
    }
}
```

### Retención de Auditoría

```java
@Service
public class AuditRetentionService {
    
    @Scheduled(cron = "0 0 4 * * ?") // Diario a las 4 AM
    public void applyRetentionPolicy() {
        // Archivar logs antiguos
        LocalDateTime cutoff = LocalDateTime.now().minusMonths(12);
        archiveOldLogs(cutoff);
        
        // Eliminar logs muy antiguos
        LocalDateTime deleteCutoff = LocalDateTime.now().minusYears(5);
        deleteOldLogs(deleteCutoff);
    }
    
    private void archiveOldLogs(LocalDateTime cutoff) {
        // Mover logs a almacenamiento de archivo
        List<AuditLog> oldLogs = auditLogRepository.findByCreatedAtBefore(cutoff);
        archiveService.archive(oldLogs);
    }
    
    private void deleteOldLogs(LocalDateTime cutoff) {
        // Eliminar logs muy antiguos
        auditLogRepository.deleteByCreatedAtBefore(cutoff);
    }
}
```

## Consecuencias

### Positivas
- **Trazabilidad**: Rastro completo de cambios
- **Seguridad**: Seguimiento de accesos y operaciones
- **Cumplimiento**: Cumplimiento de regulaciones
- **Debugging**: Facilita debugging y troubleshooting

### Negativas
- **Almacenamiento**: Requiere espacio para logs
- **Performance**: Puede afectar performance si no está optimizado

### Mitigaciones
- Logging asíncrono
- Índices optimizados
- Retención configurable
- Archivo de logs antiguos

## Implementación

### Herramientas

**Auditoría:**
- **Hibernate Envers**: Para auditoría automática
- **Spring AOP**: Para auditoría con aspectos
- **PostgreSQL**: Para almacenamiento con índices optimizados

## Notas

- Auditoría debe ser asíncrona para no afectar performance
- Índices deben ser optimizados para búsquedas frecuentes
- Retención debe ser configurable
- Documentar qué se audita y por qué

