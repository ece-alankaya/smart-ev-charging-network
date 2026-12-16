package edu.comp301.ev.reservation.client;

import com.github.tomakehurst.wiremock.WireMockServer;

import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.client.dto.ConnectorType;
import edu.comp301.ev.reservation.client.dto.PointStatus;
import edu.comp301.ev.reservation.config.StationClientConfig;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.*;

import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;

class StationClientTest {

    private WireMockServer wireMockServer;
    private StationClient stationClient;

    @BeforeEach
    void setUp() {

        wireMockServer = new WireMockServer(
                options().dynamicPort()
        );

        wireMockServer.start();

        StationClientConfig config = new StationClientConfig();

        stationClient = new StationClient(
                config.stationRestClient(
                        wireMockServer.baseUrl(),
                        "test-service-key",
                        Duration.ofMillis(500),
                        Duration.ofSeconds(2)
                )
        );
    }

    @AfterEach
    void tearDown() {
        wireMockServer.stop();
    }

    @Test
    void shouldReturnChargingPointSuccessfully() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader(
                                                "Content-Type",
                                                "application/json"
                                        )
                                        .withBody("""
                                                {
                                                  "id": 101,
                                                  "stationId": 1,
                                                  "connectorType": "TYPE_2",
                                                  "powerKw": 22.00,
                                                  "status": "AVAILABLE",
                                                  "available": true,
                                                  "pricePerKwh": 7.50,
                                                  "currency": "TRY"
                                                }
                                                """)
                        )
        );

        PointDto point = stationClient.getPoint(101L);

        assertNotNull(point);
        assertEquals(101L, point.id());
        assertEquals(1L, point.stationId());
        assertEquals(ConnectorType.TYPE_2, point.connectorType());
        assertEquals(new BigDecimal("22.00"), point.powerKw());
        assertEquals(PointStatus.AVAILABLE, point.status());
        assertTrue(point.available());
        assertEquals(new BigDecimal("7.50"), point.pricePerKwh());
        assertEquals("TRY", point.currency());

        wireMockServer.verify(
                1,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/101")
                )
        );
    }
    @Test
    void shouldThrowNotFoundWhenChargingPointDoesNotExist() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/999"))
                        .willReturn(
                                aResponse().withStatus(404)
                        )
        );

        ReservationException exception = assertThrows(
                ReservationException.class,
                () -> stationClient.getPoint(999L)
        );

        assertEquals(
                ErrorCode.NOT_FOUND,
                exception.getErrorCode()
        );

        wireMockServer.verify(
                1,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/999")
                )
        );
    }
    @Test
    void shouldRetryWhenStationServiceIsUnavailable() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .willReturn(
                                aResponse().withStatus(503)
                        )
        );

        ReservationException exception = assertThrows(
                ReservationException.class,
                () -> stationClient.getPoint(101L)
        );

        assertEquals(
                ErrorCode.DEPENDENCY_UNAVAILABLE,
                exception.getErrorCode()
        );

        wireMockServer.verify(
                2,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/101")
                )
        );
    }
    @Test
    void shouldReturnPointAfterSuccessfulRetry() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .inScenario("Station Recovery")
                        .whenScenarioStateIs(STARTED)
                        .willReturn(aResponse().withStatus(503))
                        .willSetStateTo("Recovered")
        );

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .inScenario("Station Recovery")
                        .whenScenarioStateIs("Recovered")
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader(
                                                "Content-Type",
                                                "application/json"
                                        )
                                        .withBody("""
                                            {
                                              "id": 101,
                                              "stationId": 1,
                                              "connectorType": "TYPE_2",
                                              "powerKw": 22.00,
                                              "status": "AVAILABLE",
                                              "available": true,
                                              "pricePerKwh": 7.50,
                                              "currency": "TRY"
                                            }
                                            """)
                        )
        );

        PointDto point = stationClient.getPoint(101L);

        assertNotNull(point);
        assertEquals(101L, point.id());
        assertTrue(point.available());

        wireMockServer.verify(
                2,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/101")
                )
        );
    }
    @Test
    void shouldThrowDependencyUnavailableWhenStationTimesOut() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withFixedDelay(3000)
                        )
        );

        ReservationException exception = assertThrows(
                ReservationException.class,
                () -> stationClient.getPoint(101L)
        );

        assertEquals(
                ErrorCode.DEPENDENCY_UNAVAILABLE,
                exception.getErrorCode()
        );

        wireMockServer.verify(
                2,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/101")
                )
        );
    }
    @Test
    void shouldSendServiceKeyHeader() {

        wireMockServer.stubFor(
                get(urlEqualTo("/internal/charging-points/101"))
                        .withHeader(
                                "X-Service-Key",
                                equalTo("test-service-key")
                        )
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader(
                                                "Content-Type",
                                                "application/json"
                                        )
                                        .withBody("""
                                            {
                                              "id": 101,
                                              "stationId": 1,
                                              "connectorType": "TYPE_2",
                                              "powerKw": 22.00,
                                              "status": "AVAILABLE",
                                              "available": true,
                                              "pricePerKwh": 7.50,
                                              "currency": "TRY"
                                            }
                                            """)
                        )
        );

        PointDto point = stationClient.getPoint(101L);

        assertNotNull(point);
        assertEquals(101L, point.id());

        wireMockServer.verify(
                1,
                getRequestedFor(
                        urlEqualTo("/internal/charging-points/101")
                ).withHeader(
                        "X-Service-Key",
                        equalTo("test-service-key")
                )
        );
    }


    @Test
    void decodesMaintenanceWithoutRetrying() {
        String path = "/internal/charging-points/101";
        wireMockServer.stubFor(get(urlEqualTo(path)).willReturn(okJson("""
                {"id":101,"stationId":1,"connectorType":"TYPE_2","powerKw":22.00,
                 "status":"OUT_OF_SERVICE","available":false,"pricePerKwh":7.50,"currency":"TRY"}
                """)));

        PointDto point = stationClient.getPoint(101L);

        assertEquals(PointStatus.OUT_OF_SERVICE, point.status());
        assertFalse(point.available());
        wireMockServer.verify(1, getRequestedFor(urlEqualTo(path)));
    }

    @Test
    void doesNotRetryWhenStationRejectsTheServiceCredential() {
        String path = "/internal/charging-points/101";
        wireMockServer.stubFor(get(urlEqualTo(path)).willReturn(aResponse().withStatus(403)));

        ReservationException failure = assertThrows(ReservationException.class, () -> stationClient.getPoint(101L));

        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE, failure.getErrorCode());
        wireMockServer.verify(1, getRequestedFor(urlEqualTo(path)));
    }

}
