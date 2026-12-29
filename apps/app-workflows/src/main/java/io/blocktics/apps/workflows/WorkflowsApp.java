package io.blocktics.apps.workflows;

import io.blocktics.platform.app.AppContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.NavContribution;
import io.blocktics.platform.app.Permission;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import io.blocktics.platform.app.SlotContribution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "blocktics.features.workflows", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowsApp implements PlatformApp {

    private static final Logger log = LoggerFactory.getLogger(WorkflowsApp.class);

    @Override
    public AppDescriptor descriptor() {
        return AppDescriptor.bundled(
                "workflows",
                "1.0.0",
                "Motor de Flujos de Trabajo",
                "Motor declarativo de flujos de trabajo guiados por pasos, formularios dinámicos y aprobaciones",
                new String[]{"workflows", "form-builder", "screen-flow"}
        );
    }

    @Override
    public List<RouteDefinition> routes() {
        return List.of(
                RouteDefinition.prefix("/admin/workflows"),
                RouteDefinition.publicPrefix("/w"),
                RouteDefinition.publicPrefix("/api/v1/workflows")
        );
    }

    @Override
    public List<Permission> permissions() {
        return List.of(
                Permission.of("workflows:manage"),
                Permission.of("workflows:view"),
                Permission.of("workflows:submissions:read"),
                Permission.of("workflows:approve")
        );
    }

    @Override
    public void onInstall(AppContext ctx) {
        log.info("Instalando app Workflows — esquemas y migraciones listas");
    }

    @Override
    public List<NavContribution> navigation() {
        return List.of(
                NavContribution.secured("Flujos de Trabajo", "queue-list", "/admin/workflows", 30, "workflows:manage")
        );
    }

    @Override
    public List<SlotContribution> widgets() {
        return List.of(
                SlotContribution.secured("dashboard.widgets", "/admin/workflows/widgets/stats", 20, "workflows:manage")
        );
    }

    @Override
    public void onUninstall(AppContext ctx) {
        log.info("Desinstalando app Workflows para tenant — datos preservados y auditados");
    }
}
