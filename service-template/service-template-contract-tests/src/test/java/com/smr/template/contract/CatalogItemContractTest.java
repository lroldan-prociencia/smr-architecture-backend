package com.smr.template.contract;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smr.template.api.adapter.CatalogItemController;
import com.smr.template.api.exception.GlobalExceptionHandler;
import com.smr.template.api.filter.CorrelationIdFilter;
import com.smr.template.application.service.CatalogItemService;
import com.smr.template.config.SecurityConfig;
import com.smr.template.domain.exception.CatalogItemIdConflictException;
import com.smr.template.domain.exception.CatalogItemNotFoundException;
import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.exception.InvalidParentCatalogItemException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemDetails;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemPage;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contrato de {@code /v1/catalog-items} según {@code service-template-v1.yaml}: códigos HTTP,
 * {@code ProblemDetail} del catálogo de ADR-016 ({@code type} URN, {@code instance}, {@code correlationId}
 * y {@code errors}) y seguridad por rol (token de M01, ADR-029) o scope (token de Cognito, ADR-015). El caso de uso
 * se simula, y también el resolvedor de emisores: la validación del token la prueba {@code JwtTokenConfigTest}.
 */
@WebMvcTest(CatalogItemController.class)
@ContextConfiguration(classes = {CatalogItemController.class, GlobalExceptionHandler.class, CorrelationIdFilter.class,
        SecurityConfig.class, CatalogItemContractTest.WebSecurityTestConfig.class})
class CatalogItemContractTest {

    private static final String BASE_PATH = "/v1/catalog-items";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String COMMON_PROBLEM = "urn:smr:problem:common:";
    private static final String API_PROBLEM = "urn:smr:problem:service-template:";
    private static final String VALID_CREATE_BODY = """
            {"catalogType": "MONEDA", "code": "PEN", "description": "Sol peruano", "sortOrder": 1}
            """;
    private static final String VALID_UPDATE_BODY = """
            {"catalogType": "MONEDA", "code": "PEN", "description": "Sol peruano", "status": "ACTIVE", "version": 3}
            """;

    /** El slice no registra la infraestructura de Spring Security que {@link SecurityConfig} necesita. */
    @Configuration
    @EnableWebSecurity
    static class WebSecurityTestConfig {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CatalogItemService catalogItemService;

    @MockitoBean
    private AuthenticationManagerResolver<HttpServletRequest> authenticationManagerResolver;

    private static final AuthenticationManager REJECTING_MANAGER = authentication -> {
        throw new InvalidBearerTokenException("Invalid signature");
    };

    private static JwtRequestPostProcessor readToken() {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_smr-service-template/catalog-items:read"));
    }

    private static JwtRequestPostProcessor writeToken() {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_smr-service-template/catalog-items:write"));
    }

    private static JwtRequestPostProcessor userToken(String role) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static CatalogItem sampleItem() {
        return CatalogItem.create(new CatalogItemId(120),
                new CatalogItemDetails("MONEDA", "PEN", "Sol peruano", null, 1, null, null, null));
    }

    @Test
    void shouldReturnUnauthorizedWhenTokenIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturnProblemDetailWhenTokenIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120"))
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("No autenticado"));
    }

    @Test
    void shouldKeepBearerChallengeHeaderWhenTokenIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120"))
                .andExpect(header().string("WWW-Authenticate", org.hamcrest.Matchers.startsWith("Bearer")));
    }

    @Test
    void shouldReturnProblemDetailWhenTokenIsInvalid() throws Exception {
        given(authenticationManagerResolver.resolve(any())).willReturn(REJECTING_MANAGER);

        mockMvc.perform(get(BASE_PATH + "/120").header("Authorization", "Bearer invalid.token.value"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Se requiere un token de acceso válido."));
    }

    @Test
    void shouldReportInvalidTokenErrorInChallengeHeaderWhenTokenIsInvalid() throws Exception {
        given(authenticationManagerResolver.resolve(any())).willReturn(REJECTING_MANAGER);

        mockMvc.perform(get(BASE_PATH + "/120").header("Authorization", "Bearer invalid.token.value"))
                .andExpect(header().string("WWW-Authenticate",
                        org.hamcrest.Matchers.containsString("error=\"invalid_token\"")));
    }

    @Test
    void shouldReturnForbiddenWhenReadScopeIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120").with(writeToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnOkWhenUserHasCatalogManagerRole() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(get(BASE_PATH + "/120").with(userToken("smr-catalog-manager")))
                .andExpect(status().isOk());
    }

    @Test
    void shouldReturnForbiddenWhenUserLacksCatalogManagerRole() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120").with(userToken("smr-evaluator")))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnCreatedWhenUserWithCatalogManagerRoleCreatesCatalogItem() throws Exception {
        given(catalogItemService.createCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(post(BASE_PATH).with(userToken("smr-catalog-manager"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void shouldReturnCatalogItemWhenItExists() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(get(BASE_PATH + "/120").with(readToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void shouldReturnInternalServerErrorProblemWhenUnexpectedFailureOccurs() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willThrow(new IllegalStateException("db down"));

        mockMvc.perform(get(BASE_PATH + "/120").with(readToken()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void shouldNotExposeInternalMessageWhenUnexpectedFailureOccurs() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willThrow(new IllegalStateException("db down"));

        mockMvc.perform(get(BASE_PATH + "/120").with(readToken()))
                .andExpect(jsonPath("$.detail").value("Ocurrió un error inesperado. Intente nuevamente más tarde."));
    }

    @Test
    void shouldReturnNotFoundProblemWhenCatalogItemDoesNotExist() throws Exception {
        given(catalogItemService.getCatalogItem(any()))
                .willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)));

        mockMvc.perform(get(BASE_PATH + "/999").with(readToken()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void shouldReturnBadRequestWhenPageSizeExceedsMaximum() throws Exception {
        mockMvc.perform(get(BASE_PATH).param("size", "201").with(readToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnPageMetadataWhenListingCatalogItems() throws Exception {
        given(catalogItemService.listCatalogItems(any())).willReturn(new CatalogItemPage(List.of(sampleItem()), 1));

        mockMvc.perform(get(BASE_PATH).param("catalogType", "MONEDA").with(readToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void shouldReturnCreatedWithLocationWhenCatalogItemIsCreated() throws Exception {
        given(catalogItemService.createCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/v1/catalog-items/120"));
    }

    @Test
    void shouldReturnForbiddenWhenWriteScopeIsMissingOnCreate() throws Exception {
        mockMvc.perform(post(BASE_PATH).with(readToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnBadRequestWhenDescriptionIsMissing() throws Exception {
        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"catalogType": "MONEDA"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnUnprocessableContentWhenParentIsInvalid() throws Exception {
        given(catalogItemService.createCatalogItem(any()))
                .willThrow(InvalidParentCatalogItemException.notFound(new CatalogItemId(45)));

        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void shouldReturnConflictWhenAssignedIdIsAlreadyInUse() throws Exception {
        given(catalogItemService.createCatalogItem(any()))
                .willThrow(new CatalogItemIdConflictException(new CatalogItemId(20602)));

        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void shouldExposeVersionWhenGettingCatalogItem() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(get(BASE_PATH + "/120").with(readToken()))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void shouldReturnOkWhenCatalogItemIsUpdated() throws Exception {
        given(catalogItemService.updateCatalogItem(any())).willReturn(sampleItem());

        mockMvc.perform(put(BASE_PATH + "/120").with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_UPDATE_BODY))
                .andExpect(status().isOk());
    }

    @Test
    void shouldReturnBadRequestWhenUpdateVersionIsMissing() throws Exception {
        mockMvc.perform(put(BASE_PATH + "/120").with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"catalogType": "MONEDA", "description": "Sol peruano", "status": "ACTIVE"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnConflictWhenUpdateVersionIsStale() throws Exception {
        given(catalogItemService.updateCatalogItem(any()))
                .willThrow(new CatalogItemVersionConflictException(new CatalogItemId(120)));

        mockMvc.perform(put(BASE_PATH + "/120").with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_UPDATE_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void shouldReturnNoContentWhenCatalogItemIsDeactivated() throws Exception {
        mockMvc.perform(delete(BASE_PATH + "/120").with(writeToken()))
                .andExpect(status().isNoContent());
    }

    @Test
    void shouldReturnNotFoundWhenDeactivatingMissingCatalogItem() throws Exception {
        willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)))
                .given(catalogItemService).deactivateCatalogItem(any());

        mockMvc.perform(delete(BASE_PATH + "/999").with(writeToken()))
                .andExpect(status().isNotFound());
    }

    // --- Formato ProblemDetail (ADR-016) ---

    @Test
    void shouldReturnUnauthenticatedProblemTypeWhenTokenIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120"))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "unauthenticated"));
    }

    @Test
    void shouldReturnForbiddenProblemTypeWhenScopeIsMissing() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/120").with(writeToken()))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "forbidden"));
    }

    @Test
    void shouldEchoRequestCorrelationIdInProblemWhenRequestFails() throws Exception {
        given(catalogItemService.getCatalogItem(any()))
                .willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)));

        mockMvc.perform(get(BASE_PATH + "/999").with(readToken()).header("X-Correlation-Id", "abc-123"))
                .andExpect(jsonPath("$.correlationId").value("abc-123"));
    }

    @Test
    void shouldReturnRequestPathAsInstanceWhenRequestFails() throws Exception {
        given(catalogItemService.getCatalogItem(any()))
                .willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)));

        mockMvc.perform(get(BASE_PATH + "/999").with(readToken()))
                .andExpect(jsonPath("$.instance").value(BASE_PATH + "/999"));
    }

    @Test
    void shouldReturnBusinessProblemTypeWhenCatalogItemDoesNotExist() throws Exception {
        given(catalogItemService.getCatalogItem(any()))
                .willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)));

        mockMvc.perform(get(BASE_PATH + "/999").with(readToken()))
                .andExpect(jsonPath("$.type").value(API_PROBLEM + "catalog-item-not-found"));
    }

    @Test
    void shouldReturnFixedBusinessTitleWhenCatalogItemDoesNotExist() throws Exception {
        given(catalogItemService.getCatalogItem(any()))
                .willThrow(new CatalogItemNotFoundException(new CatalogItemId(999)));

        mockMvc.perform(get(BASE_PATH + "/999").with(readToken()))
                .andExpect(jsonPath("$.title").value("Ítem de catálogo no encontrado"));
    }

    @Test
    void shouldReturnCommonConcurrencyConflictTypeWhenUpdateVersionIsStale() throws Exception {
        given(catalogItemService.updateCatalogItem(any()))
                .willThrow(new CatalogItemVersionConflictException(new CatalogItemId(120)));

        mockMvc.perform(put(BASE_PATH + "/120").with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_UPDATE_BODY))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "concurrency-conflict"));
    }

    @Test
    void shouldReturnIdConflictProblemTypeWhenAssignedIdIsAlreadyInUse() throws Exception {
        given(catalogItemService.createCatalogItem(any()))
                .willThrow(new CatalogItemIdConflictException(new CatalogItemId(20602)));

        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(jsonPath("$.type").value(API_PROBLEM + "catalog-item-id-conflict"));
    }

    @Test
    void shouldReturnInvalidParentProblemTypeWhenParentIsInvalid() throws Exception {
        given(catalogItemService.createCatalogItem(any()))
                .willThrow(InvalidParentCatalogItemException.notFound(new CatalogItemId(45)));

        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_CREATE_BODY))
                .andExpect(jsonPath("$.type").value(API_PROBLEM + "invalid-parent-catalog-item"));
    }

    @Test
    void shouldReturnBodyPointerWhenDescriptionIsMissing() throws Exception {
        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"catalogType": "MONEDA"}
                                """))
                .andExpect(jsonPath("$.errors[0].pointer").value("#/description"));
    }

    @Test
    void shouldReturnValidationErrorTypeWhenPageSizeExceedsMaximum() throws Exception {
        mockMvc.perform(get(BASE_PATH).param("size", "201").with(readToken()))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "validation-error"));
    }

    @Test
    void shouldReturnParameterNameWhenPageSizeExceedsMaximum() throws Exception {
        mockMvc.perform(get(BASE_PATH).param("size", "201").with(readToken()))
                .andExpect(jsonPath("$.errors[0].parameter").value("size"));
    }

    @Test
    void shouldReturnMalformedRequestTypeWhenBodyIsNotJson() throws Exception {
        mockMvc.perform(post(BASE_PATH).with(writeToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{not-json"))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "malformed-request"));
    }

    @Test
    void shouldReturnInternalErrorTypeWhenUnexpectedFailureOccurs() throws Exception {
        given(catalogItemService.getCatalogItem(any())).willThrow(new IllegalStateException("db down"));

        mockMvc.perform(get(BASE_PATH + "/120").with(readToken()))
                .andExpect(jsonPath("$.type").value(COMMON_PROBLEM + "internal-error"));
    }
}
