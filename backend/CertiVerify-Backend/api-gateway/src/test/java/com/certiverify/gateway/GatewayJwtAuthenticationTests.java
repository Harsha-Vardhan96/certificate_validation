package com.certiverify.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
public class GatewayJwtAuthenticationTests {

    @Autowired
    private WebTestClient webClient;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private String createToken(String subject, String role, Long userId, long offsetMillis, String secretOverride) {
        byte[] keyBytes = Decoders.BASE64.decode(secretOverride != null ? secretOverride : jwtSecret);
        SecretKey key = Keys.hmacShaKeyFor(keyBytes);

        Map<String, Object> claims = new HashMap<>();
        if (role != null) {
            claims.put("role", role);
        }
        if (userId != null) {
            claims.put("userId", userId);
        }

        long now = System.currentTimeMillis();
        return Jwts.builder()
                .claims(claims)
                .subject(subject)
                .issuedAt(new Date(now - 60_000))
                .expiration(new Date(now + offsetMillis))
                .signWith(key)
                .compact();
    }

    @Test
    public void validStudentJwtPassesGatewayAuthOnProtectedRoute() {
        String token = createToken("student@test.com", "STUDENT", 24L, 3_600_000, null);

        // Gateway validates token and attempts to route to APPLICATION-SERVICE (503 since no Eureka in unit test, NOT 401/403)
        webClient.get().uri("/api/applications/my")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().is5xxServerError();
    }

    @Test
    public void expiredJwtRejectedWith401OnProtectedRoute() {
        String expiredToken = createToken("student@test.com", "STUDENT", 24L, -60_000, null);

        webClient.get().uri("/api/applications/my")
                .header("Authorization", "Bearer " + expiredToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    public void wrongSignatureJwtRejectedWith401OnProtectedRoute() {
        String otherSecret = "1111111111111111111111111111111111111111111111111111111111111111";
        String badToken = createToken("student@test.com", "STUDENT", 24L, 3_600_000, otherSecret);

        webClient.get().uri("/api/applications/my")
                .header("Authorization", "Bearer " + badToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    public void jwtMissingRoleClaimRejectedWith401OnProtectedRoute() {
        String missingRoleToken = createToken("student@test.com", null, 24L, 3_600_000, null);

        webClient.get().uri("/api/applications/my")
                .header("Authorization", "Bearer " + missingRoleToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    public void missingTokenRejectedWith401OnAdminAuthRoute() {
        webClient.post().uri("/api/auth/admin/users")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    public void expiredTokenDoesNotBlockPublicLoginOrVerifyRoutes() {
        String expiredToken = createToken("student@test.com", "STUDENT", 24L, -60_000, null);

        // Public login route passes Gateway security (503 due to no backend instance, NOT 401)
        webClient.post().uri("/api/auth/login")
                .header("Authorization", "Bearer " + expiredToken)
                .exchange()
                .expectStatus().is5xxServerError();

        // Public verify route passes Gateway security (503 due to no backend instance, NOT 401)
        webClient.get().uri("/api/verify/123e4567-e89b-12d3-a456-426614174000")
                .header("Authorization", "Bearer " + expiredToken)
                .exchange()
                .expectStatus().is5xxServerError();
    }
}
