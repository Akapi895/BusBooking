package com.example.busbooking.security;

import com.example.busbooking.platform.api.RequestCorrelationFilter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestCorrelationFilterTest {
    private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

    @Test
    void generatesRequestIdAndClearsMdc() throws Exception {
        var req = new MockHttpServletRequest("GET", "/api/trips");
        var res = new MockHttpServletResponse();
        var seenInMdc = new AtomicReference<String>();

        filter.doFilter(req, res, (request, response) -> seenInMdc.set(MDC.get(RequestCorrelationFilter.MDC_KEY)));

        String header = res.getHeader(RequestCorrelationFilter.HEADER);
        assertThat(header).isNotBlank();
        assertThat(seenInMdc.get()).isEqualTo(header);
        assertThat(MDC.get(RequestCorrelationFilter.MDC_KEY)).isNull();
    }

    @Test
    void preservesValidIncomingRequestId() throws Exception {
        var req = new MockHttpServletRequest("GET", "/api/trips");
        req.addHeader(RequestCorrelationFilter.HEADER, "req-abc_123.45");
        var res = new MockHttpServletResponse();
        var seenInMdc = new AtomicReference<String>();

        filter.doFilter(req, res, (request, response) -> seenInMdc.set(MDC.get(RequestCorrelationFilter.MDC_KEY)));

        assertThat(res.getHeader(RequestCorrelationFilter.HEADER)).isEqualTo("req-abc_123.45");
        assertThat(seenInMdc.get()).isEqualTo("req-abc_123.45");
        assertThat(MDC.get(RequestCorrelationFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesUnsafeIncomingRequestId() throws Exception {
        var req = new MockHttpServletRequest("GET", "/api/trips");
        req.addHeader(RequestCorrelationFilter.HEADER, "bad\nid with spaces");
        var res = new MockHttpServletResponse();

        filter.doFilter(req, res, (request, response) -> {});

        String header = res.getHeader(RequestCorrelationFilter.HEADER);
        assertThat(header).isNotBlank().isNotEqualTo("bad\nid with spaces");
        assertThat(MDC.get(RequestCorrelationFilter.MDC_KEY)).isNull();
    }

    @Test
    void clearsMdcWhenDownstreamThrows() {
        var req = new MockHttpServletRequest("GET", "/api/trips");
        var res = new MockHttpServletResponse();
        FilterChain failing = (request, response) -> { throw new IllegalStateException("boom"); };

        assertThatThrownBy(() -> filter.doFilter(req, res, failing)).isInstanceOf(IllegalStateException.class);
        assertThat(MDC.get(RequestCorrelationFilter.MDC_KEY)).isNull();
    }
}
