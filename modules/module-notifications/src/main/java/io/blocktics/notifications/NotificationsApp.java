package io.blocktics.notifications;

import io.blocktics.platform.app.AppContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.NavContribution;
import io.blocktics.platform.app.Permission;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import io.blocktics.platform.app.SlotContribution;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "blocktics.features.notifications", name = "enabled", havingValue = "true", matchIfMissing = true)
public class NotificationsApp implements PlatformApp {

    private static final Logger log = LoggerFactory.getLogger(NotificationsApp.class);

    @Override
    public AppDescriptor descriptor() {
        return AppDescriptor.of(
                "notifications",
                "1.0.0",
                "Notificaciones",
                "Centro de notificaciones in-app en tiempo real (SSE/HTMX) y correo electrónico",
                new String[]{"notifications", "messaging"},
                new String[0]
        );
    }

    @Override
    public List<RouteDefinition> routes() {
        return List.of(
                RouteDefinition.prefix("/admin/notifications"),
                RouteDefinition.prefix("/api/v1/notifications")
        );
    }

    @Override
    public List<Permission> permissions() {
        return List.of(
                Permission.of("notifications:read"),
                Permission.of("notifications:send"),
                Permission.of("notifications:manage")
        );
    }

    @Override
    public void onInstall(AppContext ctx) {
        if (ctx != null && ctx.dataSource() != null) {
            Flyway.configure()
                    .dataSource(ctx.dataSource())
                    .locations("classpath:db/plugin-migration/notifications")
                    .table("bt_notif_schema_history")
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .load()
                    .migrate();
            log.info("Esquema de module-notifications migrado para instancia {}", ctx.instanceId());
        }
    }

    @Override
    public List<NavContribution> navigation() {
        return List.of(
                NavContribution.controlPanel("Notificaciones", "bell", "/admin/notifications", 45, "notifications:read")
        );
    }

    @Override
    public List<SlotContribution> widgets() {
        return List.of(
                SlotContribution.secured("dashboard.widgets", "/admin/notifications/widgets/unread", 15, "notifications:read")
        );
    }
}
