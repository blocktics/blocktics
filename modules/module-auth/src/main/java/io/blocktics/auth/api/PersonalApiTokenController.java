package io.blocktics.auth.api;

import io.blocktics.auth.domain.PersonalApiToken;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.PasswordConfirmation;
import io.blocktics.auth.service.PersonalApiTokenService;
import io.blocktics.auth.service.PersonalApiTokenService.CreatedToken;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tokens de API propios, con JWT (RULE-AUTH-010). Un token de API no sirve aquí: no puede crear ni revocar otros. */
@RestController
@RequestMapping("/api/v1/auth/tokens")
@PreAuthorize("isAuthenticated()")
public class PersonalApiTokenController {

    private final PersonalApiTokenService tokenService;
    private final PasswordConfirmation passwordConfirmation;

    public PersonalApiTokenController(PersonalApiTokenService tokenService, PasswordConfirmation passwordConfirmation) {
        this.tokenService = tokenService;
        this.passwordConfirmation = passwordConfirmation;
    }

    @GetMapping
    public List<TokenSummaryDto> listMyTokens(@AuthenticationPrincipal User user) {
        return tokenService.listUserTokens(user.getInstance().getId(), user.getId()).stream()
            .map(TokenSummaryDto::from).toList();
    }

    @PostMapping
    public CreatedToken create(@AuthenticationPrincipal User user, @RequestBody CreateTokenRequest body,
                               HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader("User-Agent");
        switch (passwordConfirmation.confirm(user, body.password(), ip, userAgent)) {
            case BLOCKED -> throw new IllegalArgumentException("Demasiados intentos. Espera 15 minutos.");
            case WRONG -> throw new IllegalArgumentException("La contraseña no es correcta.");
            case CONFIRMED -> { }
        }
        return tokenService.createToken(user.getInstance().getId(), user.getId(), body.name(), body.scopes(),
            body.expiresInDays(), ip, userAgent);
    }

    @DeleteMapping("/{id}")
    public void revoke(@AuthenticationPrincipal User user, @PathVariable UUID id, HttpServletRequest request) {
        tokenService.revokeToken(user.getInstance().getId(), user.getId(), id,
            request.getRemoteAddr(), request.getHeader("User-Agent"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> rejected(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(e.getMessage())));
    }

    public record TokenSummaryDto(
            UUID id, String name, String tokenPrefix, String scopes,
            OffsetDateTime expiresAt, OffsetDateTime lastUsedAt, boolean revoked
    ) {
        static TokenSummaryDto from(PersonalApiToken t) {
            return new TokenSummaryDto(t.getId(), t.getName(), t.getTokenPrefix(), t.getScopes(),
                    t.getExpiresAt(), t.getLastUsedAt(), t.isRevoked());
        }
    }

    public record CreateTokenRequest(String name, List<String> scopes, Integer expiresInDays, String password) {
        /** Spring puede escribir el cuerpo en el log con nivel DEBUG. */
        @Override
        public String toString() {
            return "CreateTokenRequest[name=" + name + ", scopes=" + scopes + "]";
        }
    }
}
