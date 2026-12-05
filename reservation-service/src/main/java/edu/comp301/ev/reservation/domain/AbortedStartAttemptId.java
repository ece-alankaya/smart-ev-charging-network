package edu.comp301.ev.reservation.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class AbortedStartAttemptId implements Serializable {

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "charging_session_id", nullable = false)
    private Long chargingSessionId;

    public AbortedStartAttemptId() {
    }

    public AbortedStartAttemptId(Long reservationId,
                                 Long chargingSessionId) {
        this.reservationId = reservationId;
        this.chargingSessionId = chargingSessionId;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public void setReservationId(Long reservationId) {
        this.reservationId = reservationId;
    }

    public Long getChargingSessionId() {
        return chargingSessionId;
    }

    public void setChargingSessionId(Long chargingSessionId) {
        this.chargingSessionId = chargingSessionId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }

        if (!(o instanceof AbortedStartAttemptId)) {
            return false;
        }

        AbortedStartAttemptId that = (AbortedStartAttemptId) o;

        return Objects.equals(reservationId, that.reservationId)
                && Objects.equals(chargingSessionId, that.chargingSessionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(reservationId, chargingSessionId);
    }
}