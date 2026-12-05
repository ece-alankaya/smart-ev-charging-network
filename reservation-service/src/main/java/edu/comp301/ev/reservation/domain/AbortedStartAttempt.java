package edu.comp301.ev.reservation.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "aborted_start_attempts")
public class AbortedStartAttempt {

    @EmbeddedId
    private AbortedStartAttemptId id;

    public AbortedStartAttempt() {
    }

    public AbortedStartAttempt(Long reservationId,
                               Long chargingSessionId) {

        this.id = new AbortedStartAttemptId(
                reservationId,
                chargingSessionId
        );
    }

    public AbortedStartAttemptId getId() {
        return id;
    }

    public void setId(AbortedStartAttemptId id) {
        this.id = id;
    }
}