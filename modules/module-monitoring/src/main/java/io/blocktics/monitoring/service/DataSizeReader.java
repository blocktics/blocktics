package io.blocktics.monitoring.service;

import io.blocktics.platform.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Lo que ocupan los datos de esta instalación: base y archivos. Se mide cada hora, porque recorre todos los archivos. */
@Component
public class DataSizeReader {

    private static final Logger log = LoggerFactory.getLogger(DataSizeReader.class);

    private final ObjectProvider<DataSource> dataSource;
    private final ObjectProvider<MediaStorage> storage;
    private volatile Long bytes;

    public DataSizeReader(ObjectProvider<DataSource> dataSource, ObjectProvider<MediaStorage> storage) {
        this.dataSource = dataSource;
        this.storage = storage;
    }

    /** Nulo si todavía no se ha medido o la última medición falló: un total a medias engañaría. */
    public Long bytes() {
        return bytes;
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 15_000)
    void measure() {
        try {
            bytes = databaseBytes() + filesBytes();
        } catch (SQLException | RuntimeException e) {
            bytes = null;
            log.warn("No se pudo medir lo que ocupan los datos: {}", e.toString());
        }
    }

    private long databaseBytes() throws SQLException {
        try (Connection connection = dataSource.getObject().getConnection();
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("SELECT pg_database_size(current_database())")) {
            row.next();
            return row.getLong(1);
        }
    }

    private long filesBytes() {
        return storage.getIfAvailable() instanceof StoredFilesSize files ? files.storedBytes() : 0;
    }
}
