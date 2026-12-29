package io.blocktics.backup.security;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Permisos declarados por {@code module-backup} según ADR-0057 y ADR-0060.
 */
@Component
public class BackupPermissions implements PermissionContribution {

    public static final String READ = "backup:snapshots:read";
    public static final String CREATE = "backup:snapshots:create";
    public static final String DOWNLOAD = "backup:snapshots:download";
    public static final String DELETE = "backup:snapshots:delete";
    public static final String RESTORE = "backup:snapshots:restore";
    public static final String MANAGE_CONFIG = "backup:config:manage";

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
                PermissionDefinition.site(READ, "Respaldos", "Ver respaldos",
                        "Consultar historial de respaldos, metadatos, checksums y auditoría"),
                PermissionDefinition.site(CREATE, "Respaldos", "Crear respaldos",
                        "Generar respaldos manuales de configuración y registros"),
                PermissionDefinition.site(DOWNLOAD, "Respaldos", "Descargar respaldos",
                        "Descargar archivos cifrados de respaldo (.btbak.enc)"),
                PermissionDefinition.instance(DELETE, "Respaldos", "Eliminar respaldos",
                        "Eliminar respaldos almacenados en el servidor"),
                PermissionDefinition.instance(RESTORE, "Respaldos", "Restaurar respaldos",
                        "Ejecutar simulaciones (dry-run) y restauración desde respaldos"),
                PermissionDefinition.instance(MANAGE_CONFIG, "Respaldos", "Configurar política de respaldos",
                        "Configurar programación automática y retención de respaldos")
        );
    }
}
