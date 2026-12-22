package com.smr.template.api.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.smr.template.application.audit.ActorType;
import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.FailedWriteAudit;
import com.smr.template.application.audit.FailedWriteRequest;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AccessAuditFilterTest {

    private static final AuditContext CONTEXT = new AuditContext(ActorType.USER, "user-sub", "web-client", null,
            "203.0.113.25", "/v1/catalog-items", "POST", "createCatalogItem", "corr-1");

    private final FailedWriteAudit failedWriteAudit = mock(FailedWriteAudit.class);
    private final AccessAuditFilter filter = new AccessAuditFilter(failedWriteAudit);

    private static MockHttpServletRequest request(String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/v1/catalog-items");
        request.setAttribute(AuditContextFilter.AUDIT_CONTEXT_ATTRIBUTE, CONTEXT);
        return request;
    }

    private static FilterChain respondingWith(int status) {
        return (request, response) -> ((MockHttpServletResponse) response).setStatus(status);
    }

    @Test
    void shouldRecordFailedWriteWhenWriteEndsInUnprocessableEntity() throws Exception {
        filter.doFilter(request("POST"), new MockHttpServletResponse(), respondingWith(422));

        verify(failedWriteAudit).record(any());
    }

    @Test
    void shouldRecordFailedWriteWhenWriteEndsInServerError() throws Exception {
        ArgumentCaptor<FailedWriteRequest> captor = ArgumentCaptor.forClass(FailedWriteRequest.class);

        filter.doFilter(request("PUT"), new MockHttpServletResponse(), respondingWith(500));

        verify(failedWriteAudit).record(captor.capture());
        assertThat(captor.getValue().httpStatus()).isEqualTo(500);
    }

    @Test
    void shouldNotRecordFailedWriteWhenWriteSucceeds() throws Exception {
        filter.doFilter(request("POST"), new MockHttpServletResponse(), respondingWith(201));

        verify(failedWriteAudit, never()).record(any());
    }

    @Test
    void shouldNotRecordFailedWriteWhenAccessIsForbidden() throws Exception {
        filter.doFilter(request("DELETE"), new MockHttpServletResponse(), respondingWith(403));

        verify(failedWriteAudit, never()).record(any());
    }

    @Test
    void shouldNotRecordFailedWriteWhenReadFails() throws Exception {
        filter.doFilter(request("GET"), new MockHttpServletResponse(), respondingWith(404));

        verify(failedWriteAudit, never()).record(any());
    }

    @Test
    void shouldNotRecordFailedWriteWhenRequestMatchesNoOperation() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/unknown/15");
        request.setAttribute(AuditContextFilter.AUDIT_CONTEXT_ATTRIBUTE, new AuditContext(ActorType.USER, "user-sub",
                "web-client", null, "203.0.113.25", null, "POST", null, "corr-1"));

        filter.doFilter(request, new MockHttpServletResponse(), respondingWith(404));

        verify(failedWriteAudit, never()).record(any());
    }

    @Test
    void shouldCarryProblemTypeOfFailedWrite() throws Exception {
        MockHttpServletRequest request = request("POST");
        request.setAttribute(AccessAuditFilter.PROBLEM_TYPE_ATTRIBUTE, "urn:smr:problem:common:validation-error");
        ArgumentCaptor<FailedWriteRequest> captor = ArgumentCaptor.forClass(FailedWriteRequest.class);

        filter.doFilter(request, new MockHttpServletResponse(), respondingWith(400));

        verify(failedWriteAudit).record(captor.capture());
        assertThat(captor.getValue().problemType()).isEqualTo("urn:smr:problem:common:validation-error");
    }
}
