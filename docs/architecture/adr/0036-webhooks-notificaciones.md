# ADR-0036: Webhooks y Sistema de Notificaciones

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema de webhooks y notificaciones para permitir integraciones externas y notificar eventos importantes a usuarios y sistemas externos.

Requisitos:
- Webhooks para integraciones externas
- Notificaciones en tiempo real
- Retry logic para webhooks fallidos
- Gestión de suscripciones
- Eventos configurables

## Decisión

Implementar **sistema de webhooks y notificaciones** con retry logic, gestión de suscripciones y eventos configurables.

### Sistema de Webhooks

#### 1. Gestión de Webhooks

**Estructura:**
```java
@Entity
public class Webhook {
    @Id
    private UUID id;
    
    private UUID instanceId;
    private UUID organizationId;
    private UUID siteId;
    
    private String url;
    private String secret; // Para firmar webhooks
    private List<String> events; // Eventos suscritos
    private boolean active;
    private Integer retryCount;
    private Duration timeout;
    
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
```

#### 2. Eventos Disponibles

**Eventos:**
- `content.created`
- `content.updated`
- `content.deleted`
- `content.published`
- `content.unpublished`
- `user.created`
- `user.updated`
- `page.created`
- `page.updated`
- `page.deleted`

#### 3. Envío de Webhooks

**Estrategia:**
```java
@Service
public class WebhookService {
    
    @Autowired
    private WebhookRepository webhookRepository;
    
    @Autowired
    private WebhookClient webhookClient;
    
    @Async
    public void sendWebhook(String event, Object payload) {
        List<Webhook> webhooks = webhookRepository
            .findActiveByEvent(event);
        
        for (Webhook webhook : webhooks) {
            try {
                sendWebhook(webhook, event, payload);
            } catch (Exception e) {
                handleWebhookFailure(webhook, event, payload, e);
            }
        }
    }
    
    private void sendWebhook(Webhook webhook, String event, Object payload) {
        WebhookPayload webhookPayload = new WebhookPayload();
        webhookPayload.setEvent(event);
        webhookPayload.setPayload(payload);
        webhookPayload.setTimestamp(LocalDateTime.now());
        webhookPayload.setSignature(calculateSignature(webhookPayload, webhook.getSecret()));
        
        webhookClient.post(webhook.getUrl(), webhookPayload);
    }
}
```

#### 4. Retry Logic

**Estrategia:**
```java
@Service
public class WebhookRetryService {
    
    private static final int MAX_RETRIES = 3;
    private static final Duration INITIAL_DELAY = Duration.ofSeconds(5);
    
    public void handleWebhookFailure(Webhook webhook, String event, 
                                     Object payload, Exception error) {
        WebhookAttempt attempt = new WebhookAttempt();
        attempt.setWebhookId(webhook.getId());
        attempt.setEvent(event);
        attempt.setPayload(payload);
        attempt.setError(error.getMessage());
        attempt.setAttemptNumber(getAttemptNumber(webhook.getId()));
        
        if (attempt.getAttemptNumber() < MAX_RETRIES) {
            // Programar retry con exponential backoff
            Duration delay = INITIAL_DELAY.multipliedBy(
                (long) Math.pow(2, attempt.getAttemptNumber())
            );
            
            scheduleRetry(webhook, event, payload, delay);
        } else {
            // Marcar como fallido
            markWebhookAsFailed(webhook);
        }
    }
}
```

### Sistema de Notificaciones

#### 1. Canales de Notificación

**Canales:**
- **In-App**: Notificaciones en la aplicación
- **Email**: Notificaciones por email
- **SMS**: Notificaciones por SMS (opcional)
- **Push**: Notificaciones push (opcional)

#### 2. Gestión de Notificaciones

**Estructura:**
```java
@Entity
public class Notification {
    @Id
    private UUID id;
    
    private UUID userId;
    private String type;
    private String title;
    private String message;
    private String channel; // IN_APP, EMAIL, SMS, PUSH
    private boolean read;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
}
```

#### 3. Preferencias de Notificación

**Estructura:**
```java
@Entity
public class NotificationPreferences {
    @Id
    private UUID id;
    
    private UUID userId;
    private Map<String, List<String>> preferences; 
    // { "content.created": ["IN_APP", "EMAIL"], ... }
}
```

### Eventos Configurables

#### 1. Sistema de Eventos

**Estructura:**
```java
@Component
public class EventPublisher {
    
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    
    public void publishEvent(String eventType, Object source, Object payload) {
        ApplicationEvent event = new CustomEvent(eventType, source, payload);
        eventPublisher.publishEvent(event);
    }
}
```

#### 2. Listeners

**Ejemplo:**
```java
@Component
public class ContentEventListener {
    
    @Autowired
    private WebhookService webhookService;
    
    @Autowired
    private NotificationService notificationService;
    
    @EventListener
    public void handleContentCreated(ContentCreatedEvent event) {
        // Enviar webhooks
        webhookService.sendWebhook("content.created", event.getContent());
        
        // Enviar notificaciones
        notificationService.sendNotification(
            "content.created",
            event.getContent()
        );
    }
}
```

## Consecuencias

### Positivas
- **Integraciones**: Facilita integraciones externas
- **Notificaciones**: Notificaciones en tiempo real
- **Flexibilidad**: Eventos configurables
- **Confiabilidad**: Retry logic para webhooks

### Negativas
- **Complejidad**: Sistema más complejo
- **Overhead**: Overhead de webhooks y notificaciones
- **Mantenimiento**: Requiere mantenimiento

### Mitigaciones
- Webhooks asíncronos
- Queue para webhooks
- Retry logic con exponential backoff
- Monitoreo de webhooks

## Implementación

### Herramientas

**Webhooks:**
- **Spring Events**: Sistema de eventos
- **Spring WebClient**: Cliente HTTP para webhooks
- **Redis pub/sub**: Para procesamiento asíncrono de webhooks (proyectos pequeños)
- **Cola de mensajes enterprise**: Queue para webhooks (opcional, solo para proyectos grandes/empresariales)

**Notificaciones:**
- **Spring Mail**: Para emails
- **WebSockets**: Para notificaciones en tiempo real

**Nota:** Message Queue (cola de mensajes enterprise) es **opcional** y solo se usa para proyectos grandes/empresariales. Para proyectos pequeños, se usa Redis pub/sub o procesamiento síncrono simple.

## Notas

- Webhooks para integraciones externas
- Retry logic para confiabilidad
- Notificaciones en múltiples canales
- Preferencias configurables por usuario
- Eventos configurables

