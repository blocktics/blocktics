package io.blocktics.auth.web;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.repository.InstanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/admin/instances")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class InstanceAdminController {

    private static final Logger log = LoggerFactory.getLogger(InstanceAdminController.class);

    private final InstanceRepository instanceRepository;

    public InstanceAdminController(InstanceRepository instanceRepository) {
        this.instanceRepository = instanceRepository;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("instances", instanceRepository.findAll());
        model.addAttribute("statuses", Instance.InstanceStatus.values());
        return "instances/list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        Instance instance = new Instance();
        instance.setStatus(Instance.InstanceStatus.ACTIVE);
        model.addAttribute("instance", instance);
        model.addAttribute("statuses", Instance.InstanceStatus.values());
        model.addAttribute("formAction", "/admin/instances");
        return "instances/form";
    }

    @PostMapping
    public String create(@ModelAttribute Instance instance, RedirectAttributes ra) {
        try {
            if (instanceRepository.existsByDomain(instance.getDomain())) {
                ra.addFlashAttribute("errorMessage", "Ya existe una instancia con el dominio '" + instance.getDomain() + "'");
                return "redirect:/admin/instances/new";
            }
            instanceRepository.save(instance);
            ra.addFlashAttribute("successMessage", "Instancia creada correctamente");
        } catch (Exception e) {
            log.error("Error creando instancia", e);
            ra.addFlashAttribute("errorMessage", "Error al crear instancia: " + e.getMessage());
        }
        return "redirect:/admin/instances";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return instanceRepository.findById(id).map(instance -> {
            model.addAttribute("instance", instance);
            model.addAttribute("statuses", Instance.InstanceStatus.values());
            model.addAttribute("formAction", "/admin/instances/" + id);
            return "instances/form";
        }).orElse("redirect:/admin/instances");
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @ModelAttribute Instance updated, RedirectAttributes ra) {
        return instanceRepository.findById(id).map(instance -> {
            instance.setName(updated.getName());
            instance.setDescription(updated.getDescription());
            instance.setStatus(updated.getStatus());
            if (!instance.getDomain().equals(updated.getDomain())
                    && instanceRepository.existsByDomain(updated.getDomain())) {
                ra.addFlashAttribute("errorMessage", "El dominio '" + updated.getDomain() + "' ya está en uso");
                return "redirect:/admin/instances/" + id + "/edit";
            }
            instance.setDomain(updated.getDomain());
            instanceRepository.save(instance);
            ra.addFlashAttribute("successMessage", "Instancia actualizada");
            return "redirect:/admin/instances";
        }).orElseGet(() -> {
            ra.addFlashAttribute("errorMessage", "Instancia no encontrada");
            return "redirect:/admin/instances";
        });
    }

    @PostMapping("/{id}/suspend")
    public String suspend(@PathVariable UUID id, RedirectAttributes ra) {
        instanceRepository.findById(id).ifPresent(instance -> {
            instance.setStatus(Instance.InstanceStatus.SUSPENDED);
            instanceRepository.save(instance);
        });
        ra.addFlashAttribute("successMessage", "Instancia suspendida");
        return "redirect:/admin/instances";
    }

    @PostMapping("/{id}/activate")
    public String activate(@PathVariable UUID id, RedirectAttributes ra) {
        instanceRepository.findById(id).ifPresent(instance -> {
            instance.setStatus(Instance.InstanceStatus.ACTIVE);
            instanceRepository.save(instance);
        });
        ra.addFlashAttribute("successMessage", "Instancia activada");
        return "redirect:/admin/instances";
    }
}
