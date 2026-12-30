package io.blocktics.apps.cms.domain;

import io.blocktics.apps.cms.domain.VisibilityWindow.State;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** RULE-CONTENT-007. */
class VisibilityWindowTest {

    private static LocalDate day(String iso) {
        return LocalDate.parse(iso);
    }

    private static final VisibilityWindow ONCE = VisibilityWindow.parse("2027-09-01", "2027-09-20", false);
    private static final VisibilityWindow YEARLY = VisibilityWindow.parse("2026-12-15", "2027-01-10", true);

    @Test
    void withoutDates_isAlwaysVisible() {
        VisibilityWindow window = VisibilityWindow.parse("", null, false);
        assertThat(window).isEqualTo(VisibilityWindow.ALWAYS);
        assertThat(window.visibleOn(day("2027-01-01"))).isTrue();
        assertThat(window.labelOn(day("2027-01-01"))).isEmpty();
    }

    @Test
    void bothDaysAreIncluded() {
        assertThat(ONCE.stateOn(day("2027-08-31"))).isEqualTo(State.SCHEDULED);
        assertThat(ONCE.stateOn(day("2027-09-01"))).isEqualTo(State.VISIBLE);
        assertThat(ONCE.stateOn(day("2027-09-20"))).isEqualTo(State.VISIBLE);
        assertThat(ONCE.stateOn(day("2027-09-21"))).isEqualTo(State.ENDED);
        assertThat(ONCE.nextStart(day("2027-09-21"))).isNull();
    }

    @Test
    void oneDate_limitsOnlyThatSide() {
        VisibilityWindow from = VisibilityWindow.parse("2027-09-01", null, false);
        assertThat(from.visibleOn(day("2027-08-31"))).isFalse();
        assertThat(from.visibleOn(day("2040-01-01"))).isTrue();
        VisibilityWindow until = VisibilityWindow.parse(null, "2027-09-20", false);
        assertThat(until.visibleOn(day("2020-01-01"))).isTrue();
        assertThat(until.visibleOn(day("2027-09-21"))).isFalse();
    }

    @Test
    void yearly_crossesNewYearAndComesBack() {
        assertThat(YEARLY.visibleOn(day("2025-12-20"))).as("antes de la primera temporada").isFalse();
        assertThat(YEARLY.visibleOn(day("2026-12-31"))).isTrue();
        assertThat(YEARLY.visibleOn(day("2027-01-10"))).isTrue();
        assertThat(YEARLY.visibleOn(day("2027-01-11"))).isFalse();
        assertThat(YEARLY.stateOn(day("2027-06-01"))).isEqualTo(State.SCHEDULED);
        assertThat(YEARLY.nextStart(day("2027-06-01"))).isEqualTo(day("2027-12-15"));
        assertThat(YEARLY.visibleOn(day("2030-01-05"))).isTrue();
        assertThat(YEARLY.nextStart(day("2030-01-05"))).isEqualTo(day("2030-12-15"));
    }

    @Test
    void yearly_worksWithLeapDay() {
        VisibilityWindow leap = VisibilityWindow.parse("2028-02-29", "2028-03-05", true);
        assertThat(leap.visibleOn(day("2029-02-28"))).isTrue();
        assertThat(leap.visibleOn(day("2029-03-06"))).isFalse();
    }

    @Test
    void label_showsTheDateThatMatters() {
        assertThat(YEARLY.labelOn(day("2027-06-01"))).startsWith("Programado · desde 15 dic").endsWith("2027");
        assertThat(YEARLY.labelOn(day("2027-12-20"))).startsWith("Visible · hasta 10 ene").endsWith("2028");
        assertThat(ONCE.labelOn(day("2027-10-01"))).startsWith("Terminó · 20 sep").endsWith("2027");
    }

    @Test
    void returnsWithin_onlyForSeasonsAlreadyShown() {
        assertThat(YEARLY.returnsWithin(day("2027-11-20"), 30)).isTrue();
        assertThat(YEARLY.returnsWithin(day("2027-11-01"), 30)).isFalse();
        assertThat(YEARLY.returnsWithin(day("2026-12-01"), 30)).as("primera vez: textos recién escritos").isFalse();
        assertThat(YEARLY.returnsWithin(day("2027-12-20"), 30)).as("ya visible").isFalse();
        assertThat(ONCE.returnsWithin(day("2027-08-25"), 30)).isFalse();
    }

    @Test
    void rejectsDatesThatMakeNoSense() {
        assertThatThrownBy(() -> VisibilityWindow.parse("2027-09-02", "2027-09-01", false))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("anterior");
        assertThatThrownBy(() -> VisibilityWindow.parse("2027-09-02", null, true))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repetir");
        assertThatThrownBy(() -> VisibilityWindow.parse("2027-01-01", "2028-01-01", true))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("menos de un año");
        assertThatThrownBy(() -> VisibilityWindow.parse("01/12/2027", null, false))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("AAAA-MM-DD");
    }
}
