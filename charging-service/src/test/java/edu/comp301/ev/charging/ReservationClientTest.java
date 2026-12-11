package edu.comp301.ev.charging;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class ReservationClientTest {
    private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
    private HttpServer server;
    private ReservationClient client;

    @BeforeEach
    void startFake() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::reply);
        server.start();
        client = new ReservationClient(RestClient.builder(), new JsonMapper(),
                "http://127.0.0.1:" + server.getAddress().getPort(), "test-service-key");
    }

    @AfterEach
    void stopFake() {
        server.stop(0);
    }

    @Test
    void usesTheReservationPathsAndNeverSendsUserTokenForRecoveryOrCompletion() {
        assertEquals(201L, client.validate(201, "test-jwt").reservationId());
        assertEquals(301L, client.start(201, 301, "test-jwt").chargingSessionId());
        client.complete(201, 301);
        assertEquals("ABORTED", client.resolveStart(201, 301).outcome());

        assertEquals(List.of(
                new Call("GET", "/api/reservations/201/validate", "Bearer test-jwt", "test-service-key", ""),
                new Call("PATCH", "/api/reservations/201/start", "Bearer test-jwt", "test-service-key", "{\"chargingSessionId\":301}"),
                new Call("PATCH", "/api/reservations/201/complete", null, "test-service-key", "{\"chargingSessionId\":301}"),
                new Call("PATCH", "/internal/reservations/201/start-resolution", null, "test-service-key", "{\"chargingSessionId\":301}")
        ), calls);
    }

    @Test
    void preservesDeterministicConflictFromReservation() {
        var error = assertThrows(ApiFailure.class, () -> client.start(999, 301, "test-jwt"));
        assertEquals(409, error.status);
        assertEquals("START_ABORTED", error.code);
    }

    private void reply(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            calls.add(new Call(exchange.getRequestMethod(), path, exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("X-Service-Key"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String grant = """
                    {"reservationId":201,"userId":10,"stationId":1,"chargingPointId":101,"pricePerKwh":7.5000,
                     "currency":"TRY","powerKw":22,"chargingSessionId":301,"chargingStartedAt":"2026-12-10T14:00:00Z"}
                    """;
            String response = path.endsWith("/start-resolution") ? """
                    {"outcome":"ABORTED","grant":null}
                    """ : grant;
            int status = 200;
            if (path.contains("/999/")) {
                status = 409;
                response = "{\"code\":\"START_ABORTED\"}";
            }
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private record Call(String method, String path, String authorization, String serviceKey, String body) {}
}
