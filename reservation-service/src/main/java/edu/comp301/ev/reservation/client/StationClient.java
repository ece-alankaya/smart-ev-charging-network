package edu.comp301.ev.reservation.client;

import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

@Component
public class StationClient {

    private final RestClient restClient;

    public StationClient(
            @Qualifier("stationRestClient")
            RestClient restClient
    ) {
        this.restClient = restClient;
    }

    public PointDto getPoint(Long chargingPointId) {

        for (int attempt = 1; attempt <= 2; attempt++) {

            try {

                PointDto point = restClient.get()
                        .uri("/internal/charging-points/{id}",
                                chargingPointId)
                        .retrieve()
                        .body(PointDto.class);

                if (point == null) {
                    throw unavailable();
                }

                return point;

            } catch (HttpClientErrorException.NotFound ex) {

                throw new ReservationException(
                        ErrorCode.NOT_FOUND,
                        "Charging point not found."
                );

            } catch (ResourceAccessException ex) {

                if (attempt == 2) {
                    throw unavailable();
                }

                waitBeforeRetry();

            } catch (HttpServerErrorException ex) {

                int status = ex.getStatusCode().value();

                boolean retryable =
                        status == 502 ||
                                status == 503 ||
                                status == 504;

                if (!retryable || attempt == 2) {
                    throw unavailable();
                }

                waitBeforeRetry();

            } catch (RestClientException ex) {

                throw unavailable();
            }
        }

        throw unavailable();
    }

    private void waitBeforeRetry() {

        try {
            Thread.sleep(200);

        } catch (InterruptedException ex) {

            Thread.currentThread().interrupt();

            throw unavailable();
        }
    }

    private ReservationException unavailable() {

        return new ReservationException(
                ErrorCode.DEPENDENCY_UNAVAILABLE,
                "Station Service is unavailable."
        );
    }
}