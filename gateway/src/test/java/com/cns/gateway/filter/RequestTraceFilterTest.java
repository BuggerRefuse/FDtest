package com.cns.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

class RequestTraceFilterTest {

    private final RequestTraceFilter filter = new RequestTraceFilter();

    @Test
    void generatesRequestIdWhenAbsent() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/api/instances").build());
        ServerWebExchange[] forwarded = new ServerWebExchange[1];
        GatewayFilterChain chain = current -> {
            forwarded[0] = current;
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        String requestId = forwarded[0].getRequest().getHeaders().getFirst(RequestTraceFilter.REQUEST_ID_HEADER);
        assertThat(requestId).isNotBlank();
        assertThat(exchange.getResponse().getHeaders().getFirst(RequestTraceFilter.REQUEST_ID_HEADER))
                .isEqualTo(requestId);
    }

    @Test
    void reusesIncomingRequestId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gateway.test/api/instances")
                        .header(RequestTraceFilter.REQUEST_ID_HEADER, "req-123")
                        .build());
        ServerWebExchange[] forwarded = new ServerWebExchange[1];
        GatewayFilterChain chain = current -> {
            forwarded[0] = current;
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(forwarded[0].getRequest().getHeaders().getFirst(RequestTraceFilter.REQUEST_ID_HEADER))
                .isEqualTo("req-123");
    }
}