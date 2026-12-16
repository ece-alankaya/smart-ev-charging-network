package edu.comp301.ev.reservation.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import org.slf4j.MDC;

@Configuration
public class StationClientConfig {

    @Bean
    public RestClient stationRestClient(

            @Value("${station.base-url}")
            String baseUrl,

            @Value("${station.service-key}")
            String serviceKey,

            @Value("${station.connect-timeout}")
            Duration connectTimeout,

            @Value("${station.read-timeout}")
            Duration readTimeout

    ) {

        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("X-Service-Key", serviceKey)
                .requestInterceptor(StationClientConfig::forwardRequestId)
                .build();
    }

    static org.springframework.http.client.ClientHttpResponse forwardRequestId(
            org.springframework.http.HttpRequest request, byte[] body,
            org.springframework.http.client.ClientHttpRequestExecution execution) throws java.io.IOException {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId != null) {
            request.getHeaders().set(RequestIdFilter.HEADER, requestId);
        }
        return execution.execute(request, body);
    }
}
