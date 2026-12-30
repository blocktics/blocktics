package io.blocktics.apps.cms.dto;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PageLayoutDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sectionsLayout_deserializesCollectsContentIdsAndBuildsSafeBackgroundCss() throws Exception {
        UUID c1 = UUID.randomUUID();
        UUID c2 = UUID.randomUUID();
        String json = """
                {
                  "template": "sections-v2",
                  "sections": [
                    {
                      "id": "sec-hero",
                      "name": "Hero Full Bleed",
                      "width": "full",
                      "contentWidth": "boxed",
                      "columns": "100",
                      "paddingY": "xl",
                      "cardChrome": "transparent",
                      "background": {
                        "type": "gradient-animated",
                        "gradientFrom": "#4f46e5",
                        "gradientVia": "#7c3aed",
                        "gradientTo": "#06b6d4",
                        "gradientDirection": "135deg",
                        "gradientSpeed": "normal",
                        "textTone": "light"
                      },
                      "slots": [
                        [ { "id": "%s", "type": "content", "title": "Hero" } ]
                      ]
                    },
                    {
                      "id": "sec-cols",
                      "name": "Dos Columnas",
                      "width": "contained",
                      "contentWidth": "wide",
                      "columns": "67-33",
                      "slots": [
                        [ { "id": "%s", "type": "content", "title": "Principal" } ],
                        [ { "type": "widget", "widgetCode": "content-list", "title": "Lista" } ]
                      ]
                    }
                  ]
                }
                """.formatted(c1, c2);

        PageLayoutDto dto = objectMapper.readValue(json, PageLayoutDto.class);

        assertThat(dto.hasSections()).isTrue();
        assertThat(dto.collectAllContentIds()).containsExactly(c1, c2);

        List<PageLayoutDto.LayoutSectionDto> sections = dto.resolvedSections();
        assertThat(sections).hasSize(2);

        PageLayoutDto.LayoutSectionDto hero = sections.get(0);
        assertThat(hero.isFullWidth()).isTrue();
        assertThat(hero.getCardChrome()).isEqualTo("transparent");
        assertThat(hero.paddingYClass()).isEqualTo("py-24");
        assertThat(hero.getBackground().isAnimatedGradient()).isTrue();
        assertThat(hero.getBackground().inlineBackgroundStyle())
                .contains("linear-gradient(135deg, #4f46e5 0%, #7c3aed 50%, #06b6d4 100%)")
                .contains("animation: btGradientFlow 12s ease infinite;");
        assertThat(hero.getBackground().textToneClass()).contains("bt-tone-light");

        PageLayoutDto.LayoutSectionDto cols = sections.get(1);
        assertThat(cols.isFullWidth()).isFalse();
        assertThat(cols.columnCount()).isEqualTo(2);
        assertThat(cols.slotColSpanClass(0)).isEqualTo("lg:col-span-8");
        assertThat(cols.slotColSpanClass(1)).isEqualTo("lg:col-span-4");
    }

    @Test
    void sectionColumns_acceptFreeWidthsAndKeepPresetClasses() {
        PageLayoutDto.LayoutSectionDto sec = new PageLayoutDto.LayoutSectionDto();

        sec.setColumns("20-50-30");
        assertThat(sec.columnCount()).isEqualTo(3);
        assertThat(sec.gridTemplateClass()).isEqualTo("grid bt-cols-custom bt-cols-3");
        assertThat(sec.gridStyle()).isEqualTo("--bt-cols: minmax(0, 20fr) minmax(0, 50fr) minmax(0, 30fr);");
        assertThat(sec.slotColSpanClass(0)).isEmpty();

        sec.setColumns("17-17-17-17-16-16");
        assertThat(sec.columnCount()).isEqualTo(6);

        for (String preset : List.of("100", "50-50", "67-33", "33-67", "75-25", "25-75", "33-33-33", "25-25-25-25")) {
            sec.setColumns(preset);
            assertThat(sec.getColumns()).isEqualTo(preset);
            assertThat(sec.gridTemplateClass()).doesNotContain("bt-cols-custom");
            assertThat(sec.gridStyle()).isEmpty();
        }
    }

    @Test
    void sectionColumns_fallBackToOneColumnWhenInvalid() {
        PageLayoutDto.LayoutSectionDto sec = new PageLayoutDto.LayoutSectionDto();
        for (String invalid : Arrays.asList(null, "", "abc", "50", "5-95", "60-60", "100-0", "50-50;color:red",
                "15-15-14-14-14-14-14", "99999999999-1")) {
            sec.setColumns(invalid);
            assertThat(sec.getColumns()).as("columns=%s", invalid).isEqualTo("100");
            assertThat(sec.columnCount()).isEqualTo(1);
            assertThat(sec.gridStyle()).isEmpty();
        }
    }

    @Test
    void legacyZonesLayout_autoConvertsToResolvedSections() throws Exception {
        UUID heroId = UUID.randomUUID();
        UUID mainId = UUID.randomUUID();
        UUID sidebarId = UUID.randomUUID();

        String legacyJson = """
                {
                  "template": "standard",
                  "containerWidth": "wide",
                  "mainRatio": 75,
                  "zones": {
                    "hero": [ { "id": "%s", "type": "content" } ],
                    "main": [ { "id": "%s", "type": "content" } ],
                    "sidebar": [ { "id": "%s", "type": "content" } ],
                    "footer": []
                  }
                }
                """.formatted(heroId, mainId, sidebarId);

        PageLayoutDto dto = objectMapper.readValue(legacyJson, PageLayoutDto.class);
        assertThat(dto.hasSections()).isFalse();
        assertThat(dto.collectAllContentIds()).containsExactlyInAnyOrder(heroId, mainId, sidebarId);

        List<PageLayoutDto.LayoutSectionDto> sections = dto.resolvedSections();
        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).getId()).isEqualTo("sec-hero");
        assertThat(sections.get(0).getContentWidth()).isEqualTo("wide");
        assertThat(sections.get(0).getColumns()).isEqualTo("100");
        assertThat(sections.get(1).getId()).isEqualTo("sec-main");
        assertThat(sections.get(1).getColumns()).isEqualTo("75-25");
        assertThat(sections.get(1).getSlots()).hasSize(2);
        assertThat(sections.get(1).getSlots().get(0)).hasSize(1);
        assertThat(sections.get(1).getSlots().get(1)).hasSize(1);
    }

    @Test
    void sectionBackground_acceptsThemeColorNamesAndRendersCssVariables() {
        PageLayoutDto.SectionBackgroundDto bg = new PageLayoutDto.SectionBackgroundDto();
        bg.setType("solid");
        bg.setColor("Primary-Soft");
        assertThat(bg.getColor()).isEqualTo("primary-soft");
        assertThat(bg.inlineBackgroundStyle()).isEqualTo("background-color: var(--bt-primary-soft);");

        bg.setColor("white");
        assertThat(bg.inlineBackgroundStyle()).isEqualTo("background-color: #ffffff;");

        bg.setType("gradient");
        bg.setGradientFrom("deep");
        bg.setGradientVia("primary-dark");
        bg.setGradientTo("#123456");
        assertThat(bg.gradientCssImage())
                .isEqualTo("linear-gradient(135deg, var(--bt-deep) 0%, var(--bt-primary-dark) 50%, #123456 100%)");

        bg.setGradientFrom("var(--evil)");
        assertThat(bg.getGradientFrom()).isEqualTo("#4f46e5");

        bg.setType("image");
        bg.setImageUrl("/cms/x.png");
        bg.setOverlayColor("deep");
        assertThat(bg.overlayCssStyle()).startsWith("background-color: var(--bt-deep);");
    }

    @Test
    void sectionBackground_sanitizesMaliciousColorsAndUrls() {
        PageLayoutDto.SectionBackgroundDto bg = new PageLayoutDto.SectionBackgroundDto();
        bg.setType("image");
        bg.setColor("red; background: url(evil)");
        bg.setImageUrl("javascript:alert(1)");
        assertThat(bg.getColor()).isEqualTo("#ffffff");
        assertThat(bg.getImageUrl()).isEmpty();
        assertThat(bg.hasOverlay()).isFalse();

        bg.setImageUrl("https://cdn.example.com/bg.jpg'); color: red;");
        assertThat(bg.getImageUrl()).isEmpty();

        bg.setImageUrl("/cms/blocktics-site/hero-blocktics.png");
        bg.setOverlayOpacity(150);
        assertThat(bg.getImageUrl()).isEqualTo("/cms/blocktics-site/hero-blocktics.png");
        assertThat(bg.getOverlayOpacity()).isEqualTo(95);
        assertThat(bg.hasOverlay()).isTrue();
    }

    @Test
    void siteThemeMergeOverrides_preservesExistingGradientSettings() {
        Map<String, Object> existing = Map.of(
                "preset", "modern-indigo",
                "bgType", "gradient-animated",
                "bgGradientFrom", "#0f172a",
                "bgGradientVia", "#312e81",
                "bgGradientTo", "#0891b2",
                "bgGradientSpeed", "fast",
                "headerLayout", "centered"
        );

        SiteThemeConfig merged = SiteThemeConfig.mergeOverrides(existing, "modern-indigo", "#6366f1", null, null, null);
        assertThat(merged.primaryColor()).isEqualTo("#6366f1");
        assertThat(merged.bgType()).isEqualTo("gradient-animated");
        assertThat(merged.bgGradientFrom()).isEqualTo("#0f172a");
        assertThat(merged.bgGradientVia()).isEqualTo("#312e81");
        assertThat(merged.bgGradientTo()).isEqualTo("#0891b2");
        assertThat(merged.bgGradientSpeed()).isEqualTo("fast");
        assertThat(merged.headerLayout()).isEqualTo("centered");
    }

    @Test
    void sectionWindow_survivesJsonRoundTrip_andIsOmittedWhenAbsent() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        String json = "{\"sections\":[{\"id\":\"a\",\"visibleFrom\":\"2027-12-01\",\"visibleUntil\":\"2028-01-06\",\"visibleYearly\":true},{\"id\":\"b\"}]}";
        String out = mapper.writeValueAsString(mapper.readValue(json, PageLayoutDto.class));
        PageLayoutDto back = mapper.readValue(out, PageLayoutDto.class);

        org.assertj.core.api.Assertions.assertThat(back.getSections().getFirst().validatedWindow().yearly()).isTrue();
        org.assertj.core.api.Assertions.assertThat(out).containsOnlyOnce("visibleFrom").doesNotContain("visibilityWindow");
    }

    @Test
    void columnRows_roundTrip_andTheirContentsAreCollected() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        String inColumn = "11111111-1111-1111-1111-111111111111";
        String inRow = "22222222-2222-2222-2222-222222222222";
        PageLayoutDto layout = mapper.readValue("""
                {"sections":[{"id":"a","columns":"50-50",
                  "slots":[[{"id":"%s","type":"content"}],[]],
                  "rows":[[],[{"columns":"100","slots":[[]]},{"columns":"38-62","slots":[[],[{"id":"%s","type":"content"}]]}]]}]}
                """.formatted(inColumn, inRow), PageLayoutDto.class);

        PageLayoutDto back = mapper.readValue(mapper.writeValueAsString(layout), PageLayoutDto.class);
        PageLayoutDto.LayoutSectionDto section = back.resolvedSections().getFirst();

        assertThat(section.rowsOf(0)).isEmpty();
        assertThat(section.rowsOf(1)).extracting(PageLayoutDto.LayoutRowDto::getColumns).containsExactly("100", "38-62");
        assertThat(section.rowsOf(1).get(1).gridStyle()).isEqualTo("--bt-cols: minmax(0, 38fr) minmax(0, 62fr);");
        assertThat(back.collectAllContentIds()).extracting(java.util.UUID::toString).containsExactlyInAnyOrder(inColumn, inRow);
    }

    @Test
    void sectionsWithoutRows_keepTheirJsonUnchanged() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        PageLayoutDto layout = mapper.readValue("{\"sections\":[{\"id\":\"a\",\"columns\":\"50-50\",\"slots\":[[],[]]}]}", PageLayoutDto.class);

        assertThat(mapper.writeValueAsString(layout)).doesNotContain("rows");
    }
}
