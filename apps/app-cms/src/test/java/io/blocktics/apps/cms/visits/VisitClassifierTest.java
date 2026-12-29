package io.blocktics.apps.cms.visits;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VisitClassifierTest {

    private static final String CHROME_ANDROID = "Mozilla/5.0 (Linux; Android 14; SM-A546E) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
    private static final String IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1";
    private static final String IPAD = "Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
    private static final String ANDROID_TABLET = "Mozilla/5.0 (Linux; Android 13; SM-X200) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
    private static final String WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

    @Test
    void robotsAndLinkPreviewsAreNotVisits() {
        assertThat(VisitClassifier.isBot("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)")).isTrue();
        assertThat(VisitClassifier.isBot("WhatsApp/2.23.20.0 A")).isTrue();
        assertThat(VisitClassifier.isBot("facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)")).isTrue();
        assertThat(VisitClassifier.isBot("curl/8.4.0")).isTrue();
        assertThat(VisitClassifier.isBot("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 HeadlessChrome/120.0 Safari/537.36")).isTrue();
        assertThat(VisitClassifier.isBot(null)).isTrue();
        assertThat(VisitClassifier.isBot(" ")).isTrue();
        assertThat(VisitClassifier.isBot(CHROME_ANDROID)).isFalse();
        assertThat(VisitClassifier.isBot(IPHONE)).isFalse();
        assertThat(VisitClassifier.isBot(WINDOWS)).isFalse();
    }

    @Test
    void devices() {
        assertThat(VisitClassifier.device(CHROME_ANDROID)).isEqualTo("movil");
        assertThat(VisitClassifier.device(IPHONE)).isEqualTo("movil");
        assertThat(VisitClassifier.device(IPAD)).isEqualTo("tableta");
        assertThat(VisitClassifier.device(ANDROID_TABLET)).isEqualTo("tableta");
        assertThat(VisitClassifier.device(WINDOWS)).isEqualTo("escritorio");
    }

    @Test
    void sourcesFromRefererAndUtm() {
        String host = "kiosco.example";
        assertThat(VisitClassifier.source(null, null, host)).isEqualTo("directo");
        assertThat(VisitClassifier.source("https://www.google.com/", null, host)).isEqualTo("google");
        assertThat(VisitClassifier.source("https://www.bing.com/search?q=x", null, host)).isEqualTo("google");
        assertThat(VisitClassifier.source("https://l.instagram.com/?u=x", null, host)).isEqualTo("instagram");
        assertThat(VisitClassifier.source("https://lm.facebook.com/l.php?u=x", null, host)).isEqualTo("facebook");
        assertThat(VisitClassifier.source("android-app://com.whatsapp/", null, host)).isEqualTo("whatsapp");
        assertThat(VisitClassifier.source("https://www.tiktok.com/@x", null, host)).isEqualTo("tiktok");
        assertThat(VisitClassifier.source("https://kiosco.example/public/kiosco/catalogo", null, host)).isEqualTo("interno");
        assertThat(VisitClassifier.source("https://otro-blog.co/post", null, host)).isEqualTo("otro");
        assertThat(VisitClassifier.source("no es una url %%", null, host)).isEqualTo("otro");
        // utm_source manda sobre el Referer
        assertThat(VisitClassifier.source("https://www.google.com/", "ig", host)).isEqualTo("instagram");
        assertThat(VisitClassifier.source(null, "WhatsApp", host)).isEqualTo("whatsapp");
        assertThat(VisitClassifier.source(null, "volante", host)).isEqualTo("otro");
    }
}
