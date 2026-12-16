package edu.comp301.ev.reservation.persistence;

import edu.comp301.ev.reservation.domain.IdempotencyRecord;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface IdempotencyRecordRepository
        extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord>
    findByUserIdAndOperationAndIdempotencyKey(
            Long userId,
            String operation,
            UUID idempotencyKey
    );

    @Modifying
    @Query(value = """
            INSERT INTO idempotency_records (user_id, operation, idempotency_key, request_hash, status)
            VALUES (:userId, :operation, :key, :hash, 'PROCESSING')
            ON CONFLICT ON CONSTRAINT uq_idempotency_request DO NOTHING
            """, nativeQuery = true)
    int claimCreate(@Param("userId") Long userId, @Param("operation") String operation,
                    @Param("key") UUID key, @Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i FROM IdempotencyRecord i
            WHERE i.userId = :userId
            AND i.operation = :operation
            AND i.idempotencyKey = :idempotencyKey
            """)
    Optional<IdempotencyRecord> findForUpdate(
            @Param("userId") Long userId,
            @Param("operation") String operation,
            @Param("idempotencyKey") UUID idempotencyKey
    );
}