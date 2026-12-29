package io.blocktics.auth.security;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.AccessVersion;
import io.blocktics.auth.service.UserAccessLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** La sesión se cierra si el usuario ya no existe o no está activo, aunque el cambio no pasara por la aplicación. */
class AccessRefreshFilterTest {

    private final UUID userId = UUID.randomUUID();
    private final UserRepository users = mock(UserRepository.class);
    private final UserAccessLoader loader = mock(UserAccessLoader.class);
    private final AccessVersion version = new AccessVersion();
    private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
    private final MockHttpSession session = new MockHttpSession();
    private Instant now = Instant.parse("2026-12-16T15:00:00Z");
    private AccessRefreshFilter filter;

    @BeforeEach
    void setUp() {
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        filter = new AccessRefreshFilter(users, loader, version, contexts, Duration.ofSeconds(60), clock);
        when(loader.load(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        User inSession = user(User.UserStatus.ACTIVE);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(inSession, null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private User user(User.UserStatus status) {
        User u = new User();
        u.setId(userId);
        u.setUsername("encargado");
        u.setStatus(status);
        u.setAccessVersion(version.current());
        return u;
    }

    private Authentication request() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSession(session);
        filter.doFilter(req, new MockHttpServletResponse(), new MockFilterChain());
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void deletedUserLosesTheSessionAfterTheRecheckInterval() throws Exception {
        when(users.findById(userId)).thenReturn(Optional.empty());

        assertThat(request()).isNotNull();             // primera petición: solo anota la hora
        now = now.plusSeconds(30);
        assertThat(request()).isNotNull();             // aún dentro del intervalo: no consulta
        verify(users, never()).findById(any());

        now = now.plusSeconds(31);
        assertThat(request()).isNull();                // pasó el intervalo: el usuario ya no existe
        verify(contexts).saveContext(any(), any(), any());
    }

    @Test
    void inactiveOrLockedUserLosesTheSession() throws Exception {
        when(users.findById(userId)).thenReturn(Optional.of(user(User.UserStatus.LOCKED)));

        request();
        now = now.plusSeconds(61);

        assertThat(request()).isNull();
    }

    @Test
    void activeUserKeepsTheSessionWithFreshPermissions() throws Exception {
        User fresh = user(User.UserStatus.ACTIVE);
        when(users.findById(userId)).thenReturn(Optional.of(fresh));

        request();
        now = now.plusSeconds(61);

        Authentication auth = request();
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isSameAs(fresh);
        verify(loader).load(fresh);
    }

    @Test
    void passwordChangeClosesTheSession() throws Exception {
        User changed = user(User.UserStatus.ACTIVE);
        changed.setPasswordHash("nueva");
        when(users.findById(userId)).thenReturn(Optional.of(changed));
        version.onAccessChanged(null);

        assertThat(request()).isNull();
    }

    @Test
    void doesNotRecreateASessionClosedMeanwhile() throws Exception {
        when(users.findById(userId)).thenReturn(Optional.of(user(User.UserStatus.ACTIVE)));
        version.onAccessChanged(null);

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain());

        verify(contexts, never()).saveContext(any(), any(), any());
    }

    @Test
    void accessVersionChangeStillRefreshesAtOnce() throws Exception {
        when(users.findById(userId)).thenReturn(Optional.empty());
        version.onAccessChanged(null);

        assertThat(request()).isNull();
    }
}
