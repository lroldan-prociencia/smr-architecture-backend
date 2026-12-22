package com.smr.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Arranca la aplicación completa en un puerto libre y comprueba el prefijo público (ADR-022 §3.1). No usa
 * {@code backend-config} ni necesita PostgreSQL, Redis o RabbitMQ: sus conexiones se abren al primer uso.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "BACKEND_CONFIG_DIR=no-backend-config",
    "spring.datasource.url=jdbc:postgresql://localhost:1/unused",
    "smr.security.jwt.users.issuer=http://localhost:1/platform-security",
    "smr.security.jwt.users.jwk-set-uri=http://localhost:1/platform-security/jwks",
    "smr.security.jwt.users.allowed-client-ids=test-web",
    "smr.security.jwt.applications.issuer=http://localhost:1/cognito",
    "smr.security.jwt.applications.jwk-set-uri=http://localhost:1/cognito/jwks",
    "smr.security.jwt.applications.allowed-client-ids=test-client",
    "smr.outbox.relay.enabled=false",
    "management.otlp.metrics.export.enabled=false"
})
class ServiceTemplateApplicationTest {

    private static final HttpClient HTTP_CLIENT = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    void shouldServeLivenessProbeUnderApiPrefix() throws Exception {
        assertThat(get("/service-template/actuator/health/liveness").statusCode()).isEqualTo(200);
    }

    @Test
    void shouldRequireTokenOnResourceUnderApiPrefix() throws Exception {
        assertThat(get("/service-template/v1/catalog-items").statusCode()).isEqualTo(401);
    }

    @Test
    void shouldNotServeResourceWithoutApiPrefix() throws Exception {
        assertThat(get("/v1/catalog-items").statusCode()).isEqualTo(404);
    }

    @Test
    void shouldIncludeApiPrefixInProblemInstance() throws Exception {
        assertThat(get("/service-template/v1/catalog-items").body())
                .contains("\"instance\":\"/service-template/v1/catalog-items\"");
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
