package com.smr.template.api.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.smr.template.application.audit.ActorType;
import com.smr.template.application.audit.AuditContext;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AuditContextFilterTest {

    private final OperationIdResolver operationIdResolver = mock(OperationIdResolver.class);
    private final AuditContextFilter filter = new AuditContextFilter(operationIdResolver);

    @BeforeEach
    void resolveNoOperationByDefault() {
        given(operationIdResolver.resolve(any())).willReturn(OperationIdResolver.ResolvedOperation.NONE);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static void authenticate(String subject, String clientId) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256").subject(subject).claim("client_id", clientId)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private AuditContext contextSeenByController(MockHttpServletRequest request) throws Exception {
        AtomicReference<AuditContext> seen = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(AuditContext.current()));
        return seen.get();
    }

    @Test
    void shouldTakeActorFromTokenSubject() throws Exception {
        authenticate("user-sub", "web-client");

        assertThat(contextSeenByController(new MockHttpServletRequest("POST", "/v1/catalog-items")).actorId())
                .isEqualTo("user-sub");
    }

    @Test
    void shouldMarkServiceActorWhenSubjectIsClientId() throws Exception {
        authenticate("m08-client", "m08-client");

        assertThat(contextSeenByController(new MockHttpServletRequest("POST", "/v1/catalog-items")).actorType())
                .isEqualTo(ActorType.SERVICE);
    }

    @Test
    void shouldRecordRouteTemplateInsteadOfPathWithValues() throws Exception {
        authenticate("user-sub", "web-client");
        given(operationIdResolver.resolve(any())).willReturn(
                new OperationIdResolver.ResolvedOperation("updateCatalogItem", "/v1/catalog-items/{catalogItemId}"));

        assertThat(contextSeenByController(new MockHttpServletRequest("PUT", "/v1/catalog-items/15")).route())
                .isEqualTo("/v1/catalog-items/{catalogItemId}");
    }

    @Test
    void shouldRecordRemoteAddressAsSourceIp() throws Exception {
        authenticate("user-sub", "web-client");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/catalog-items");
        request.setRemoteAddr("203.0.113.25");

        assertThat(contextSeenByController(request).sourceIp()).isEqualTo("203.0.113.25");
    }

    @Test
    void shouldRecordOperationIdOfContract() throws Exception {
        authenticate("user-sub", "web-client");
        given(operationIdResolver.resolve(any())).willReturn(
                new OperationIdResolver.ResolvedOperation("createCatalogItem", "/v1/catalog-items"));

        assertThat(contextSeenByController(new MockHttpServletRequest("POST", "/v1/catalog-items")).operationId())
                .isEqualTo("createCatalogItem");
    }

    @Test
    void shouldLeaveContextUnboundWithoutToken() throws Exception {
        AtomicReference<Boolean> bound = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), new MockHttpServletResponse(),
                (req, res) -> bound.set(AuditContext.CURRENT.isBound()));

        assertThat(bound.get()).isFalse();
    }
}
