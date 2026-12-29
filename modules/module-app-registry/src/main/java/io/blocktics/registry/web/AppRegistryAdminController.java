package io.blocktics.registry.web;

import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.registry.AppRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/apps")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AppRegistryAdminController {

    private final AppRegistry appRegistry;

    public AppRegistryAdminController(AppRegistry appRegistry) {
        this.appRegistry = appRegistry;
    }

    @GetMapping
    public String list(Model model) {
        List<AppInfo> apps = appRegistry.getInstalledApps().stream()
            .map(app -> new AppInfo(
                app.descriptor(),
                app.routes().size(),
                app.permissions().size(),
                app.navigation().size()
            ))
            .collect(Collectors.toList());
        model.addAttribute("apps", apps);
        return "registry/apps";
    }

    public record AppInfo(AppDescriptor descriptor, int routeCount, int permissionCount, int navCount) {}
}
