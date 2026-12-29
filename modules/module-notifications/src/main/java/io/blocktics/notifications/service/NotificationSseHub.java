package io.blocktics.notifications.service;

import io.blocktics.platform.notifications.NotificationSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Hub en memoria de Server-Sent Events (SSE) por {@code (instanceId, userId)}.
 * Reemplaza Socket.IO con transporte HTTP nativo 100% JVM compatible con Virtual Threads.
 */
@Component
public class NotificationSseHub {

    private static final Logger log = LoggerFactory.getLogger(NotificationSseHub.class);
    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L;

    private final Map<String, List<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID instanceId, UUID userId) {
        String key = key(instanceId, userId);
        SseEmitter emitter = new SseEmitter(DEFAULT_TIMEOUT_MS);
        List<SseEmitter> list = emittersByUser.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(key, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    public void publish(UUID instanceId, UUID userId, NotificationSummary summary) {
        String key = key(instanceId, userId);
        List<SseEmitter> list = emittersByUser.get(key);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(summary));
            } catch (IOException ex) {
                log.debug("Cerrando emitter SSE inactivo para {}: {}", key, ex.getMessage());
                removeEmitter(key, emitter);
            }
        }
    }

    public int activeConnections(UUID instanceId, UUID userId) {
        List<SseEmitter> list = emittersByUser.get(key(instanceId, userId));
        return list == null ? 0 : list.size();
    }

    private void removeEmitter(String key, SseEmitter emitter) {
        List<SseEmitter> list = emittersByUser.get(key);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emittersByUser.remove(key);
            }
        }
    }

    private String key(UUID instanceId, UUID userId) {
        return instanceId + ":" + userId;
    }
}
