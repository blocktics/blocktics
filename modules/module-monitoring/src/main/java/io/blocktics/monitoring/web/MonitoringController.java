package io.blocktics.monitoring.web;

import io.blocktics.monitoring.service.MonitoringService;
import io.blocktics.monitoring.service.MonitoringService.OverviewDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** Monitoreo de la plataforma. Solo SUPER_ADMIN: muestra datos de todas las instancias (RULE-MONITOR-001). */
@Controller
@RequestMapping("/admin/monitoring")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class MonitoringController {

    private final MonitoringService monitoring;

    public MonitoringController(MonitoringService monitoring) {
        this.monitoring = monitoring;
    }

    @GetMapping
    public String page(Model model) {
        model.addAttribute("pageTitle", "Monitoreo");
        return fill(model, "monitoring/monitoring");
    }

    /** Tarjeta del inicio del panel (HTMX). */
    @GetMapping("/card")
    public String card(Model model) {
        return fill(model, "monitoring/fragments/card");
    }

    /** Contenido de la pantalla, para actualizarlo sin recargarla (HTMX). */
    @GetMapping("/detail")
    public String detail(Model model) {
        return fill(model, "monitoring/fragments/detail");
    }

    private String fill(Model model, String view) {
        OverviewDto overview = monitoring.overview();
        MonitoringFormat fmt = new MonitoringFormat();
        model.addAttribute("overview", overview);
        model.addAttribute("fmt", fmt);
        model.addAttribute("charts", new MonitoringCharts(overview, fmt));
        return view;
    }
}
