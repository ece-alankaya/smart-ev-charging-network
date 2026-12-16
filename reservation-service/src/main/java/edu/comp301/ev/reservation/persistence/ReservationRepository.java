package edu.comp301.ev.reservation.persistence;

import edu.comp301.ev.reservation.domain.Reservation;
import edu.comp301.ev.reservation.domain.ReservationStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReservationRepository
        extends JpaRepository<Reservation, Long> {

    List<Reservation> findByUserIdOrderByCreatedAtDescIdDesc(
            Long userId
    );

    boolean existsByChargingPointIdAndStatus(
            Long chargingPointId,
            ReservationStatus status
    );

    @Query("""
            SELECT COUNT(r) FROM Reservation r
            WHERE r.chargingPointId = :chargingPointId
            AND r.status IN :statuses
            AND r.startTime < :endTime
            AND r.endTime > :startTime
            """)
    long countOverlappingReservations(
            @Param("chargingPointId") Long chargingPointId,
            @Param("startTime") Instant startTime,
            @Param("endTime") Instant endTime,
            @Param("statuses") List<ReservationStatus> statuses
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM Reservation r
            WHERE r.id = :id
            """)
    Optional<Reservation> findByIdForUpdate(
            @Param("id") Long id
    );

    @Query("""
            SELECT COUNT(r) FROM Reservation r
            WHERE r.chargingPointId = :pointId
              AND r.status = edu.comp301.ev.reservation.domain.ReservationStatus.CONFIRMED
              AND r.startTime < :endTime AND r.endTime > :startTime AND r.endTime > :now
            """)
    long countActiveConfirmedOverlaps(@Param("pointId") Long pointId, @Param("startTime") Instant startTime,
                                      @Param("endTime") Instant endTime, @Param("now") Instant now);

    @Query("SELECT r.chargingPointId FROM Reservation r WHERE r.id = :id")
    Optional<Long> findChargingPointId(@Param("id") Long id);

    @Modifying
    @Query(value = """
            WITH due AS (
                SELECT id FROM reservations
                WHERE status = 'CONFIRMED' AND end_time <= :now
                ORDER BY end_time, id
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            )
            UPDATE reservations r
            SET status = 'EXPIRED', updated_at = :now, version = r.version + 1
            FROM due WHERE r.id = due.id AND r.status = 'CONFIRMED'
            """, nativeQuery = true)
    int expireDue(@Param("now") Instant now, @Param("batchSize") int batchSize);

    List<Reservation> findByStatusAndEndTimeLessThanEqual(
            ReservationStatus status,
            Instant endTime
    );
}