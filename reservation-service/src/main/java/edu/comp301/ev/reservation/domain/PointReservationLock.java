package edu.comp301.ev.reservation.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "point_reservation_locks")
public class PointReservationLock {

    @Id
    @Column(name = "charging_point_id", nullable = false)
    private Long chargingPointId;

    public PointReservationLock() {
    }

    public PointReservationLock(Long chargingPointId) {
        this.chargingPointId = chargingPointId;
    }

    public Long getChargingPointId() {
        return chargingPointId;
    }

    public void setChargingPointId(Long chargingPointId) {
        this.chargingPointId = chargingPointId;
    }
}