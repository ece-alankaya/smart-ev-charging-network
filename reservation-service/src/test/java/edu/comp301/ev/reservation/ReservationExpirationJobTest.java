package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.application.ReservationExpirationJob;
import edu.comp301.ev.reservation.application.ReservationService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class ReservationExpirationJobTest {

    @Test
    void delegatesOneBoundedBatchAtTheInjectedTime() {
        Instant now = Instant.parse("2030-01-01T10:00:00Z");
        ReservationService reservations = mock(ReservationService.class);
        var job = new ReservationExpirationJob(reservations, Clock.fixed(now, ZoneOffset.UTC));

        job.expire();

        verify(reservations).expireDueReservations(now, 100);
        verifyNoMoreInteractions(reservations);
    }
}
