package io.blocktics.apps.cms.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SiteGeneratorTest {

    @Test
    void namesThePlatformWithItsAddressUnlessTurnedOff() {
        assertThat(new SiteGenerator(true, "https://www.blocktics.org").content()).isEqualTo("BlockTics (https://www.blocktics.org)");
        assertThat(new SiteGenerator(true, "").content()).isEqualTo("BlockTics");
        assertThat(new SiteGenerator(false, "https://www.blocktics.org").content()).isNull();
    }
}
