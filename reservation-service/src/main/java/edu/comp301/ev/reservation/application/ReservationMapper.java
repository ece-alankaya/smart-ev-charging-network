package edu.comp301.ev.reservation.application;

import edu.comp301.ev.reservation.api.dto.ChargeGrantDto;
import edu.comp301.ev.reservation.api.dto.ReservationDto;
import edu.comp301.ev.reservation.domain.Reservation;
import edu.comp301.ev.reservation.domain.ReservationStatus;

import java.time.Instant;

final class ReservationMapper {

    private ReservationMapper() {
    }

    static ReservationStatus effectiveStatus(Reservation reservation, Instant now) {
        if (reservation.getStatus() == ReservationStatus.CONFIRMED
                && !reservation.getEndTime().isAfter(now)) {
            return ReservationStatus.EXPIRED;
        }
        return reservation.getStatus();
    }

    static ChargeGrantDto toGrant(Reservation reservation) {
        return new ChargeGrantDto(
                reservation.getId(), reservation.getUserId(), reservation.getStationId(),
                reservation.getChargingPointId(), reservation.getStartTime(), reservation.getEndTime(),
                reservation.getPricePerKwh(), reservation.getCurrency(), reservation.getPowerKw(),
                reservation.getStatus(), reservation.getChargingSessionId(), reservation.getChargingStartedAt()
        );
    }

    static ReservationDto toDto(Reservation reservation, Instant now) {
        return new ReservationDto(
                reservation.getId(), reservation.getUserId(), reservation.getStationId(),
                reservation.getChargingPointId(), reservation.getStartTime(), reservation.getEndTime(),
                effectiveStatus(reservation, now), reservation.getPricePerKwh(), reservation.getCurrency(),
                reservation.getCreatedAt(), reservation.getUpdatedAt()
        );
    }
}