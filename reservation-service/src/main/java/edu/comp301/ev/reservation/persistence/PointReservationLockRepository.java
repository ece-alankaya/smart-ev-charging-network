package edu.comp301.ev.reservation.persistence;

import edu.comp301.ev.reservation.domain.PointReservationLock;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PointReservationLockRepository
        extends JpaRepository<PointReservationLock, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO point_reservation_locks (charging_point_id)
            VALUES (:chargingPointId)
            ON CONFLICT (charging_point_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(
            @Param("chargingPointId") Long chargingPointId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p FROM PointReservationLock p
            WHERE p.chargingPointId = :chargingPointId
            """)
    Optional<PointReservationLock> findByIdForUpdate(
            @Param("chargingPointId") Long chargingPointId
    );
}