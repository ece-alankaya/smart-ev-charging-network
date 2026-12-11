package edu.comp301.ev.charging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.repository.Repository;

interface ChargingSessionRepository extends Repository<ChargingSession, Long> {
    java.util.Optional<ChargingSession> findById(long id);
    List<ChargingSession> findByUserIdOrderByCreatedAtDescIdDesc(long userId);
}

@Entity
@Table(name = "charging_sessions")
class ChargingSession {
    @Id
    long id;
    long reservationId;
    long userId;
    long stationId;
    long chargingPointId;
    String status;
    Instant startedAt;
    Instant endedAt;
    Long durationSeconds;
    @Column(precision = 18, scale = 3)
    BigDecimal energyKwh;
    @Column(precision = 18, scale = 4)
    BigDecimal pricePerKwh;
    String currency;
    String failureCode;
    Instant createdAt;

    protected ChargingSession() {}

    SessionDto dto() {
        return new SessionDto(id, reservationId, userId, stationId, chargingPointId, status,
                startedAt, endedAt, durationSeconds, energyKwh, pricePerKwh, currency, failureCode, createdAt);
    }
}
