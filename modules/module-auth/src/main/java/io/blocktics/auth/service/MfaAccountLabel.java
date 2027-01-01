package io.blocktics.auth.service;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Nombre con el que la cuenta aparece en la app autenticadora (RULE-AUTH-005b): «BlockTics - Proyecto» y el correo.
 * Sin el proyecto, quien administra varias instalaciones ve varias entradas iguales.
 */
@Component
public class MfaAccountLabel {

    private static final Logger log = LoggerFactory.getLogger(MfaAccountLabel.class);
    private static final String PRODUCT = "BlockTics";

    private final UserRepository userRepository;
    private final ObjectProvider<SiteContextProvider> sites;

    public MfaAccountLabel(UserRepository userRepository, ObjectProvider<SiteContextProvider> sites) {
        this.userRepository = userRepository;
        this.sites = sites;
    }

    public record Label(String issuer, String account) {}

    @Transactional(readOnly = true)
    public Label of(UUID userId, String username) {
        User user = userRepository.findById(userId).orElse(null);
        String email = user != null ? clean(user.getEmail()) : "";
        String project = user != null ? projectName(user.getInstance()) : "";
        return new Label(project.isEmpty() || project.equalsIgnoreCase(PRODUCT) ? PRODUCT : PRODUCT + " - " + project,
                         email.isEmpty() ? clean(username) : email);
    }

    /** El nombre de la instancia; si conserva el que siembra la instalación, el de su primer sitio. */
    private String projectName(Instance instance) {
        if (instance == null) return "";
        if (!instance.hasSeededName()) return clean(instance.getName());
        SiteContextProvider provider = sites.getIfAvailable();
        if (provider == null) return "";
        try {
            return provider.findSitesForInstance(instance.getId()).stream()
                .filter(site -> !site.isGlobal()).map(SiteSummary::name).map(MfaAccountLabel::clean)
                .filter(name -> !name.isEmpty()).findFirst().orElse("");
        } catch (RuntimeException e) {
            log.warn("No se pudo leer el nombre del sitio para la etiqueta de MFA: {}", e.getMessage());
            return "";
        }
    }

    /** Los dos puntos separan emisor y cuenta en la URL otpauth, así que no pueden ir dentro de los nombres. */
    private static String clean(String value) {
        return value == null ? "" : value.replace(':', ' ').strip().replaceAll("\\s+", " ");
    }
}
