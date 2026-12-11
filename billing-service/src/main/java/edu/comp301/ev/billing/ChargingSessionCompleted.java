package edu.comp301.ev.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

record ChargingSessionCompleted(UUID eventId, String eventType, Integer schemaVersion, Instant occurredAt, Data data) {
    void validate() {
        if (eventId == null || !"ChargingSessionCompleted".equals(eventType) || !Integer.valueOf(1).equals(schemaVersion)
                || occurredAt == null || data == null || !data.valid() || occurredAt.isBefore(data.endedAt())) {
            throw new IllegalArgumentException("Invalid charging completion event");
        }
    }

    record Data(Long sessionId, Long reservationId, Long userId, Long stationId, Long chargingPointId,
                Instant startedAt, Instant endedAt, Long durationSeconds, BigDecimal energyKwh,
                BigDecimal pricePerKwh, String currency) {
        boolean valid() {
            return positive(sessionId) && positive(reservationId) && positive(userId) && positive(stationId)
                    && positive(chargingPointId) && startedAt != null && endedAt != null && !endedAt.isBefore(startedAt)
                    && durationSeconds != null && Duration.between(startedAt, endedAt).getSeconds() == durationSeconds
                    && decimal(energyKwh, 3) && decimal(pricePerKwh, 4) && validCurrency();
        }

        private boolean validCurrency() {
            if (currency == null || !currency.matches("[A-Z]{3}")) {
                return false;
            }
            try {
                Currency.getInstance(currency);
                return true;
            } catch (IllegalArgumentException failure) {
                return false;
            }
        }

        private static boolean positive(Long id) {
            return id != null && id > 0;
        }

        private static boolean decimal(BigDecimal value, int scale) {
            if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.TEN.pow(18 - scale)) >= 0
                    || value.stripTrailingZeros().scale() > scale) {
                return false;
            }
            return true;
        }

        Data normalized() {
            return new Data(sessionId, reservationId, userId, stationId, chargingPointId, startedAt, endedAt,
                    durationSeconds, energyKwh.setScale(3, RoundingMode.UNNECESSARY),
                    pricePerKwh.setScale(4, RoundingMode.UNNECESSARY), currency);
        }
    }
}
