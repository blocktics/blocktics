package io.blocktics.initializer.web;

import io.blocktics.auth.service.PasswordPolicyService;
import io.blocktics.auth.service.SecurityAuditService;
import io.blocktics.initializer.domain.SetupForm;
import io.blocktics.initializer.service.SetupService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SetupControllerTest {

    private static final String TOKEN = "codigo-de-prueba-123";

    private final SetupService service = mock(SetupService.class);
    private final MockHttpSession session = new MockHttpSession();

    @Test
    void withoutTokenTheWizardStaysClosed() {
        when(service.isPristine()).thenReturn(true);
        for (String token : new String[] {null, "", "corto"}) {
            SetupController controller = controller(token);
            assertThat(controller.step1(new ExtendedModelMap(), session)).isEqualTo("redirect:/admin");
            assertThat(controller.unlock(token, request(), new ExtendedModelMap())).isEqualTo("redirect:/admin");
        }
    }

    @Test
    void configuredSystemRejectsEvenTheRightCode() {
        when(service.isPristine()).thenReturn(false);
        assertThat(controller(TOKEN).unlock(TOKEN, request(), new ExtendedModelMap())).isEqualTo("redirect:/admin");
    }

    @Test
    void noStepWorksBeforeEnteringTheCode() {
        when(service.isPristine()).thenReturn(true);
        SetupController controller = controller(TOKEN);
        ExtendedModelMap model = new ExtendedModelMap();
        SetupForm form = new SetupForm();
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(form, "form");

        assertThat(controller.step1(model, session)).isEqualTo("setup/unlock");
        assertThat(controller.unlock("otro-codigo-cualquiera", request(), model)).isEqualTo("setup/unlock");
        assertThat(controller.saveStep1(form, result, session, model)).isEqualTo("redirect:/setup");
        assertThat(controller.step2(model, session)).isEqualTo("redirect:/setup");
        assertThat(controller.saveStep2(form, result, session, model)).isEqualTo("redirect:/setup");
        assertThat(controller.step3(model, session)).isEqualTo("redirect:/setup");
        assertThat(controller.saveStep3(form, session)).isEqualTo("redirect:/setup");
        assertThat(controller.confirm(model, session)).isEqualTo("redirect:/setup");
        assertThat(controller.executeSetup(request(), session, new RedirectAttributesModelMap())).isEqualTo("redirect:/setup");
        verify(service, never()).executeWizardSetup(any());
    }

    @Test
    void theRightCodeOpensTheWizard() {
        when(service.isPristine()).thenReturn(true);
        SetupController controller = controller(TOKEN);
        String planted = session.getId();
        assertThat(controller.unlock(TOKEN, request(), new ExtendedModelMap())).isEqualTo("redirect:/setup");
        assertThat(session.getId()).as("la sesión se renueva al aceptar el código").isNotEqualTo(planted);
        assertThat(controller.step1(new ExtendedModelMap(), session)).isEqualTo("setup/step1");
        assertThat(controller.executeSetup(request(), session, new RedirectAttributesModelMap())).isEqualTo("redirect:/setup");
        verify(service, never()).executeWizardSetup(any());
    }

    @Test
    void repeatedWrongCodesAreBlockedEvenForTheRightOne() {
        Clock clock = mock(Clock.class);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        when(clock.instant()).thenReturn(start);
        SetupWizardAccess access = new SetupWizardAccess(service, mock(SecurityAuditService.class), TOKEN, clock);

        for (int i = 0; i < SetupWizardAccess.MAX_FAILURES_PER_IP; i++) {
            assertThat(access.unlock("malo", "10.0.0.1", "JUnit")).isEqualTo(SetupWizardAccess.Unlock.WRONG_CODE);
        }
        assertThat(access.unlock(TOKEN, "10.0.0.1", "JUnit")).isEqualTo(SetupWizardAccess.Unlock.TOO_MANY_ATTEMPTS);
        assertThat(access.unlock(TOKEN, "10.0.0.2", "JUnit")).isEqualTo(SetupWizardAccess.Unlock.ACCEPTED);

        for (int i = SetupWizardAccess.MAX_FAILURES_PER_IP; i < SetupWizardAccess.MAX_FAILURES; i++) {
            access.unlock("malo", "10.1.0." + i, "JUnit");
        }
        assertThat(access.unlock(TOKEN, "10.0.0.2", "JUnit")).isEqualTo(SetupWizardAccess.Unlock.TOO_MANY_ATTEMPTS);
        when(clock.instant()).thenReturn(start.plus(SetupWizardAccess.WINDOW).plus(Duration.ofSeconds(1)));
        assertThat(access.unlock(TOKEN, "10.0.0.1", "JUnit")).isEqualTo(SetupWizardAccess.Unlock.ACCEPTED);
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }

    private SetupController controller(String token) {
        return new SetupController(service, new SetupWizardAccess(service, mock(SecurityAuditService.class), token),
            mock(PasswordPolicyService.class), mock(PasswordEncoder.class), mock(SecurityAuditService.class));
    }
}
