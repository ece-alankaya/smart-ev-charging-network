package edu.comp301.ev.reservation.config;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.client.MockClientHttpRequest;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class StationRequestIdTest {

    @Test
    void forwardsTheRequestIdToStation() throws Exception {
        var request = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://station-service/internal/charging-points/101"));
        try (var ignored = MDC.putCloseable(RequestIdFilter.MDC_KEY, "test-request-id")) {
            StationClientConfig.forwardRequestId(request, new byte[0], (forwarded, body) -> {
                assertThat(forwarded.getHeaders().getFirst(RequestIdFilter.HEADER)).isEqualTo("test-request-id");
                return null;
            });
        }
    }
}
