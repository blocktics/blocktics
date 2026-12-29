package io.blocktics.backup.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Configuración del módulo de respaldos (ADR-0060).
 */
@Configuration
@ConfigurationProperties(prefix = "blocktics.backup")
public class BackupProperties {

    /** Prefijo privado dentro de MediaStorage donde se almacenan los archivos .btbak.enc. */
    private String storagePrefix = "backups";

    /** Tamaño máximo acumulado de archivos multimedia incluidos en un respaldo descargable (250 MB). */
    private long maxMediaBytes = 250L * 1024L * 1024L;

    /** Ruta al archivo que contiene la llave maestra de respaldos programados (BLOCKTICS_BACKUP_KEY_FILE). */
    private String keyFile = "";

    /** Fallback de llave maestra por variable de entorno (BLOCKTICS_BACKUP_KEY). */
    private String key = "";

    /** Longitud mínima exigida para passphrases manuales de cifrado. */
    private int minPassphraseLength = 12;

    /** Días de retención por defecto para respaldos manuales retenidos en servidor. */
    private int manualRetentionDays = 30;

    public String getStoragePrefix() { return storagePrefix; }
    public void setStoragePrefix(String storagePrefix) { this.storagePrefix = storagePrefix; }

    public long getMaxMediaBytes() { return maxMediaBytes; }
    public void setMaxMediaBytes(long maxMediaBytes) { this.maxMediaBytes = maxMediaBytes; }

    public String getKeyFile() { return keyFile; }
    public void setKeyFile(String keyFile) { this.keyFile = keyFile; }

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }

    public int getMinPassphraseLength() { return minPassphraseLength; }
    public void setMinPassphraseLength(int minPassphraseLength) { this.minPassphraseLength = minPassphraseLength; }

    public int getManualRetentionDays() { return manualRetentionDays; }
    public void setManualRetentionDays(int manualRetentionDays) { this.manualRetentionDays = manualRetentionDays; }
}
