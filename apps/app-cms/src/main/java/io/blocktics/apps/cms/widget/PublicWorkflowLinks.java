package io.blocktics.apps.cms.widget;

import io.blocktics.platform.api.PublicSiteSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Enlaces a flujos ({@code /w/{slug}[/embed]}) desde páginas del sitio que puedan ver visitantes sin sesión.
 *
 * <p>Registra en la sesión HTTP del visitante el {@code instanceId} del sitio que el servidor está
 * renderizando ({@link PublicSiteSession#SESSION_PUBLIC_INSTANCE_IDS}) y agrega el parámetro
 * {@link PublicSiteSession#INSTANCE_HINT_PARAM} a la URL. {@code app-workflows} solo acepta, para
 * anónimos, instancias registradas así: el parámetro elige entre ellas, no concede acceso.</p>
 */
public final class PublicWorkflowLinks {

    private PublicWorkflowLinks() {}

    /** Devuelve {@code url} con el parámetro de instancia, tras registrarla; sin petición web, {@code url} tal cual. */
    public static String withSiteInstance(String url, UUID siteInstanceId) {
        if (url == null || url.isEmpty() || siteInstanceId == null || !remember(siteInstanceId)) {
            return url;
        }
        return url + (url.indexOf('?') >= 0 ? '&' : '?')
                + PublicSiteSession.INSTANCE_HINT_PARAM + '=' + siteInstanceId;
    }

    /**
     * Igual que {@link #withSiteInstance(String, UUID)} y además indica el sitio que se está mostrando
     * ({@link PublicSiteSession#SITE_PARAM}), para que los registros que cree el flujo queden en ese sitio.
     * {@code app-workflows} lo valida contra la instancia antes de usarlo.
     */
    public static String withSiteInstance(String url, UUID siteInstanceId, UUID siteId) {
        if (url == null || url.isEmpty() || siteInstanceId == null || !remember(siteInstanceId)) {
            return url;
        }
        String withInstance = url + (url.indexOf('?') >= 0 ? '&' : '?')
                + PublicSiteSession.INSTANCE_HINT_PARAM + '=' + siteInstanceId;
        return siteId == null ? withInstance : withInstance + '&' + PublicSiteSession.SITE_PARAM + '=' + siteId;
    }

    /** Guarda la instancia en la sesión del visitante; {@code false} si no hay petición web en curso. */
    public static boolean remember(UUID instanceId) {
        if (instanceId == null
                || !(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return false;
        }
        HttpSession session = attrs.getRequest().getSession(true);
        String id = instanceId.toString();
        synchronized (session) {
            Object raw = session.getAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS);
            ArrayList<String> ids = new ArrayList<>();
            if (raw instanceof List<?> list) {
                for (Object o : list) {
                    if (o != null) ids.add(o.toString());
                }
            }
            ids.remove(id);
            ids.add(id);
            while (ids.size() > PublicSiteSession.MAX_REMEMBERED_INSTANCES) {
                ids.remove(0);
            }
            session.setAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS, ids);
        }
        return true;
    }
}
