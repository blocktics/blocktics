package io.blocktics.auth.controller;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.blocktics.auth.security.IntrospectionClientAuthorizer;
import io.blocktics.auth.service.IntrospectionRateLimitService;
import io.blocktics.auth.service.JwtService;
import io.blocktics.auth.service.SecurityAuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Endpoint RFC 7662 reducido para consumidores externos autorizados. */
@RestController
@RequestMapping("/api/v1/auth")
public class IntrospectionController {
    private final JwtService jwtService;
    private final IntrospectionClientAuthorizer clientAuthorizer;
    private final IntrospectionRateLimitService rateLimitService;
    private final SecurityAuditService auditService;
    private final UserRepository userRepository;

    public IntrospectionController(JwtService jwtService,
                                   IntrospectionClientAuthorizer clientAuthorizer,
                                   IntrospectionRateLimitService rateLimitService,
                                   SecurityAuditService auditService,
                                   UserRepository userRepository) {
        this.jwtService = jwtService;
        this.clientAuthorizer = clientAuthorizer;
        this.rateLimitService = rateLimitService;
        this.auditService = auditService;
        this.userRepository = userRepository;
    }

    @PostMapping("/introspect")
    public ResponseEntity<?> introspect(@Valid @RequestBody IntrospectionRequest request,
                                        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                        HttpServletRequest httpRequest) {
        if (!clientAuthorizer.authorize(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"introspection\"")
                .body(Map.of("error", "unauthorized_client"));
        }

        String clientId = clientId(authorization);
        String ip = httpRequest.getRemoteAddr();
        if (!rateLimitService.isAllowed(clientId, ip)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", "rate_limit_exceeded"));
        }

        try {
            var claims = jwtService.introspectAccessToken(request.token());
            userRepository.findById(UUID.fromString(claims.getSubject()))
                .filter(user -> user.getStatus() == User.UserStatus.ACTIVE)
                .filter(user -> jwtService.matchesCredential(request.token(), user))
                .orElseThrow(() -> new IllegalArgumentException("El token ya no vale para su cuenta"));
            audit(SecurityAuditService.SecurityEvent.INTROSPECTION, ip, true, claims.getId(), jwtService.extractKid(request.token()));
            return ResponseEntity.ok(IntrospectionResponse.active(claims));
        } catch (RuntimeException e) {
            // La respuesta deliberadamente no distingue token inválido, expirado o revocado.
            audit(SecurityAuditService.SecurityEvent.TOKEN_VALIDATION_FAILED, ip, false, null, null);
            return ResponseEntity.ok(IntrospectionResponse.inactive());
        }
    }

    private void audit(SecurityAuditService.SecurityEvent event, String ip, boolean active, String jti, String kid) {
        auditService.logSecurityEvent(event, (String) null, ip, null,
            Map.of("operation", "introspection", "active", active,
                "jti_present", jti != null, "kid_present", kid != null));
    }

    private String clientId(String authorization) {
        try {
            return new String(java.util.Base64.getDecoder().decode(authorization.substring(6)), java.nio.charset.StandardCharsets.UTF_8)
                .split(":", 2)[0];
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record IntrospectionRequest(
        @NotBlank @Size(max = 4096) String token) {
        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Campo de introspection no permitido: " + name);
        }
    }

    public record IntrospectionResponse(boolean active, @JsonProperty("token_type") String tokenType,
                                        String issuer, String subject, @JsonProperty("aud") List<String> audience,
                                        Long exp, Long iat, String jti) {
        static IntrospectionResponse inactive() {
            return new IntrospectionResponse(false, null, null, null, null, null, null, null);
        }

        static IntrospectionResponse active(io.jsonwebtoken.Claims claims) {
            Object rawAudience = claims.get("aud");
            List<String> audience = rawAudience instanceof String value ? List.of(value)
                : rawAudience instanceof Iterable<?> values ? java.util.stream.StreamSupport.stream(values.spliterator(), false)
                    .map(String::valueOf).toList() : List.of();
            Instant exp = claims.getExpiration().toInstant();
            Instant iat = claims.getIssuedAt().toInstant();
            return new IntrospectionResponse(true, "Bearer", claims.getIssuer(), claims.getSubject(), audience,
                exp.getEpochSecond(), iat.getEpochSecond(), claims.getId());
        }
    }
}
