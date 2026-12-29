package io.blocktics.lifecycle;

import io.blocktics.platform.app.AppContext;

import javax.sql.DataSource;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class AppContextImpl implements AppContext {

    private final UUID instanceId;
    private final DataSource dataSource;
    private final Map<String, Object> config;

    public AppContextImpl(UUID instanceId, DataSource dataSource, Map<String, Object> config) {
        this.instanceId = Objects.requireNonNull(instanceId, "instanceId must not be null");
        this.dataSource = dataSource;
        this.config = config != null ? config : Map.of();
    }

    @Override
    public UUID instanceId() {
        return instanceId;
    }

    @Override
    public DataSource dataSource() {
        return dataSource;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T config(String key, Class<T> type) {
        Object value = config.get(key);
        if (value == null) return null;
        return type.cast(value);
    }

    @Override
    public <T> T config(String key, Class<T> type, T defaultValue) {
        T value = config(key, type);
        return value != null ? value : defaultValue;
    }
}
