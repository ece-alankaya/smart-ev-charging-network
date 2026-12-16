package edu.comp301.ev.reservation.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Component
public class ReservationExpirationJob {

    private final ReservationService service;
    private final Clock clock;

    public ReservationExpirationJob(ReservationService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${reservation.expiration.delay-ms:30000}")
    public void expire() {
        service.expireDueReservations(clock.instant(), 100);
    }
}