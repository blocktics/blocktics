package io.blocktics.apps.cms.visits;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Clasifica una petición a una página pública (ADR-0058): si es de un robot, desde qué dispositivo y de dónde llegó.
 * Solo mira cabeceras; no guarda nada.
 */
public final class VisitClassifier {

    public static final String DIRECT = "directo";
    public static final String GOOGLE = "google";
    public static final String WHATSAPP = "whatsapp";
    public static final String INSTAGRAM = "instagram";
    public static final String FACEBOOK = "facebook";
    public static final String TIKTOK = "tiktok";
    public static final String INTERNAL = "interno";
    public static final String OTHER = "otro";

    public static final String MOBILE = "movil";
    public static final String TABLET = "tableta";
    public static final String DESKTOP = "escritorio";

    /** Robots, vistas previas de enlaces (WhatsApp, Facebook, Telegram…), herramientas y navegadores sin interfaz. */
    private static final Pattern BOT = Pattern.compile(
        "bot\\b|bot/|crawl|spider|slurp|facebookexternalhit|facebookcatalog|meta-externalagent|whatsapp|telegrambot|"
            + "preview|headless|lighthouse|pagespeed|gtmetrix|curl|wget|python|java/|okhttp|go-http|axios|node-fetch|"
            + "httpclient|libwww|monitor|uptime|scanner|feedfetcher|embedly|quora link|outbrain|vkshare|"
            + "w3c_validator|dataprovider|semrush|ahrefs|mj12|petalbot|yandex|baiduspider|bytespider|gptbot|claudebot|"
            + "ccbot|amazonbot|applebot",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern TABLET_UA = Pattern.compile("ipad|tablet|kindle|silk|playbook|(android(?!.*mobile))",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern MOBILE_UA = Pattern.compile("mobi|iphone|ipod|android|blackberry|opera mini|iemobile",
        Pattern.CASE_INSENSITIVE);

    private VisitClassifier() {}

    /** Sin User-Agent también cuenta como robot: un navegador siempre lo envía. */
    public static boolean isBot(String userAgent) {
        return userAgent == null || userAgent.isBlank() || BOT.matcher(userAgent).find();
    }

    public static String device(String userAgent) {
        if (userAgent == null) return DESKTOP;
        if (TABLET_UA.matcher(userAgent).find()) return TABLET;
        if (MOBILE_UA.matcher(userAgent).find()) return MOBILE;
        return DESKTOP;
    }

    /**
     * Origen de la visita. Manda {@code utm_source} (enlaces que el negocio comparte); si no hay, el {@code Referer}.
     *
     * @param ownHost host con el que se pidió la página: un Referer del mismo host es navegación interna
     */
    public static String source(String referer, String utmSource, String ownHost) {
        if (utmSource != null && !utmSource.isBlank()) {
            String known = known(utmSource.trim().toLowerCase(Locale.ROOT));
            return known != null ? known : OTHER;
        }
        if (referer == null || referer.isBlank()) return DIRECT;
        String host;
        try {
            host = URI.create(referer.trim()).getHost();
        } catch (Exception e) {
            return OTHER;
        }
        if (host == null || host.isBlank()) return OTHER;
        host = host.toLowerCase(Locale.ROOT);
        if (ownHost != null && host.equalsIgnoreCase(ownHost)) return INTERNAL;
        String known = known(host);
        return known != null ? known : OTHER;
    }

    /** Reconoce un host ({@code l.instagram.com}), una app de Android ({@code com.whatsapp}) o un utm_source ({@code ig}). */
    private static String known(String s) {
        if (s.contains("whatsapp") || s.equals("wa.me") || s.equals("wa")) return WHATSAPP;
        if (s.contains("instagram") || s.equals("ig")) return INSTAGRAM;
        if (s.contains("facebook") || s.contains("messenger") || s.equals("fb") || s.equals("fb.me")
            || s.endsWith("fb.com") || s.equals("m.me")) return FACEBOOK;
        if (s.contains("tiktok")) return TIKTOK;
        if (s.contains("google") || s.contains("bing.") || s.equals("bing") || s.contains("duckduckgo")
            || s.contains("yahoo") || s.contains("ecosia") || s.contains("search.brave")) return GOOGLE;
        return null;
    }
}
