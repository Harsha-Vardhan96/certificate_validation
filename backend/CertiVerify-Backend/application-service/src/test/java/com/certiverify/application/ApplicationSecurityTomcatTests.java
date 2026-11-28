package com.certiverify.application;

import com.certiverify.application.client.CertificateServiceClient;
import com.certiverify.application.client.FeignClientInterceptor;
import com.certiverify.application.model.Application;
import com.certiverify.application.model.ApplicationStatus;
import com.certiverify.application.repository.ApplicationRepository;
import com.certiverify.application.security.JwtService;
import feign.RequestTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public class ApplicationSecurityTomcatTests {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ApplicationRepository applicationRepository;

    @MockBean
    private CertificateServiceClient certificateServiceClient;

    @BeforeEach
    void setUp() {
        applicationRepository.deleteAll();
    }

    private String generateToken(Long userId, String role) {
        Map<String, Object> extraClaims = new HashMap<>();
        extraClaims.put("userId", userId);
        extraClaims.put("role", role);
        return jwtService.generateToken(extraClaims, userId + "@test.com");
    }

    private ResponseEntity<String> exchange(String path, HttpMethod method, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return restTemplate.exchange(
                "http://localhost:" + port + path,
                method,
                new HttpEntity<>(headers),
                String.class
        );
    }

    @Test
    void getRootApplicationsWithStudentJwtReturns405Not403() {
        String studentToken = generateToken(24L, "STUDENT");
        ResponseEntity<String> response = exchange("/api/applications", HttpMethod.GET, studentToken);
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, response.getStatusCode());
        assertTrue(response.getBody() != null && response.getBody().contains("GET"));
    }

    @Test
    void studentCanAccessMyApplicationsAndIsBlockedFromInstitutionAndAdminEndpoints() {
        String studentToken = generateToken(24L, "STUDENT");

        ResponseEntity<String> myResp = exchange("/api/applications/my", HttpMethod.GET, studentToken);
        assertEquals(HttpStatus.OK, myResp.getStatusCode());

        ResponseEntity<String> instResp = exchange("/api/applications/institution", HttpMethod.GET, studentToken);
        assertEquals(HttpStatus.FORBIDDEN, instResp.getStatusCode());

        ResponseEntity<String> adminResp = exchange("/api/applications/admin", HttpMethod.GET, studentToken);
        assertEquals(HttpStatus.FORBIDDEN, adminResp.getStatusCode());
    }

    @Test
    void institutionAndAdminAuthorizationMatrixEnforced() {
        String instToken = generateToken(15L, "INSTITUTION");
        String adminToken = generateToken(1L, "ADMIN");

        assertEquals(HttpStatus.OK, exchange("/api/applications/institution", HttpMethod.GET, instToken).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, exchange("/api/applications/my", HttpMethod.GET, instToken).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, exchange("/api/applications/admin", HttpMethod.GET, instToken).getStatusCode());

        assertEquals(HttpStatus.OK, exchange("/api/applications/admin", HttpMethod.GET, adminToken).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, exchange("/api/applications/my", HttpMethod.GET, adminToken).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, exchange("/api/applications/institution", HttpMethod.GET, adminToken).getStatusCode());
    }

    @Test
    void feignInterceptorPropagatesAuthorizationHeaderOnApprove() {
        Application app = new Application();
        app.setStudentId(24L);
        app.setInstitutionId(15L);
        app.setInstitutionName("KL University");
        app.setCourseName("CS101");
        app.setStatus(ApplicationStatus.PENDING);
        app = applicationRepository.save(app);

        final String[] capturedAuthHeader = new String[1];
        FeignClientInterceptor interceptor = new FeignClientInterceptor();

        when(certificateServiceClient.issueCertificate(any())).thenAnswer(inv -> {
            RequestTemplate template = new RequestTemplate();
            interceptor.apply(template);
            if (template.headers().containsKey("Authorization")) {
                capturedAuthHeader[0] = template.headers().get("Authorization").iterator().next();
            }
            return Map.of("status", "ISSUED");
        });

        String instToken = generateToken(15L, "INSTITUTION");
        ResponseEntity<String> approveResp = exchange("/api/applications/" + app.getApplicationId() + "/approve", HttpMethod.PUT, instToken);
        assertEquals(HttpStatus.OK, approveResp.getStatusCode());
        assertEquals("Bearer " + instToken, capturedAuthHeader[0]);
    }
}
