package edu.comp301.ev.reservation.application;

import edu.comp301.ev.reservation.api.dto.AvailabilityDto;
import edu.comp301.ev.reservation.api.dto.AvailabilityReason;
import edu.comp301.ev.reservation.api.dto.ReservationDto;
import edu.comp301.ev.reservation.client.StationClient;
import edu.comp301.ev.reservation.client.dto.PointStatus;
import edu.comp301.ev.reservation.domain.Reservation;
import edu.comp301.ev.reservation.domain.ReservationStatus;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import edu.comp301.ev.reservation.persistence.ReservationRepository;

import edu.comp301.ev.reservation.api.dto.CreateReservationRequest;
import edu.comp301.ev.reservation.api.dto.ChargeGrantDto;
import edu.comp301.ev.reservation.api.dto.StartOutcome;
import edu.comp301.ev.reservation.api.dto.StartResolutionDto;
import edu.comp301.ev.reservation.domain.AbortedStartAttempt;
import edu.comp301.ev.reservation.domain.AbortedStartAttemptId;
import edu.comp301.ev.reservation.persistence.AbortedStartAttemptRepository;
import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.domain.IdempotencyRecord;
import edu.comp301.ev.reservation.domain.IdempotencyStatus;
import edu.comp301.ev.reservation.persistence.IdempotencyRecordRepository;
import edu.comp301.ev.reservation.persistence.PointReservationLockRepository;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class ReservationService {

    private static final String CREATE = "CREATE_RESERVATION";

    private final AbortedStartAttemptRepository abortedStarts;
    private final IdempotencyRecordRepository idempotency;
    private final PointReservationLockRepository pointLocks;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final ReservationRepository reservations;
    private final StationClient stationClient;
    private final Clock clock;

    public ReservationService(ReservationRepository reservations, StationClient stationClient, Clock clock,
                              IdempotencyRecordRepository idempotency, PointReservationLockRepository pointLocks,
                              AbortedStartAttemptRepository abortedStarts,
                              PlatformTransactionManager transactionManager, JsonMapper json) {
        this.abortedStarts = abortedStarts;
        this.idempotency = idempotency;
        this.pointLocks = pointLocks;
        this.transactions = new TransactionTemplate(transactionManager);
        this.json = json;
        this.reservations = reservations;
        this.stationClient = stationClient;
        this.clock = clock;
    }

    public ReservationDto createReservation(Long userId, UUID key, CreateReservationRequest request) {
        if (key == null || request == null || request.chargingPointId() == null) {
            throw new ReservationException(ErrorCode.INVALID_REQUEST, "A charging point and idempotency key are required.");
        }
        String hash = hashRequest(request);
        var existing = idempotency.findByUserIdAndOperationAndIdempotencyKey(userId, CREATE, key);
        if (existing.isPresent()) {
            return replay(existing.get(), hash).unwrap();
        }

        PointDto point;
        try {
            validateSlot(request.startTime(), request.endTime(), clock.instant());
            point = stationClient.getPoint(request.chargingPointId());
        } catch (ReservationException ex) {
            return finishRejectedRequest(userId, key, hash, ex);
        }
        if (point.status() != PointStatus.AVAILABLE) {
            return finishRejectedRequest(userId, key, hash,
                    new ReservationException(ErrorCode.POINT_UNAVAILABLE, "The charging point is unavailable."));
        }

        CreateOutcome outcome;
        try {
            outcome = transactions.execute(transaction -> createUnderLock(userId, key, request, point, hash));
        } catch (DataIntegrityViolationException ex) {
            ReservationException conflict = reservationConstraintConflict(ex);
            if (conflict == null) {
                throw ex;
            }
            return finishRejectedRequest(userId, key, hash, conflict);
        }
        return outcome.unwrap();
    }

    private ReservationDto finishRejectedRequest(Long userId, UUID key, String hash, ReservationException failure) {
        // An insert waits for an uncommitted claim. A retryable failure rolls back its own claim.
        CreateOutcome outcome = transactions.execute(transaction -> {
            boolean claimed = idempotency.claimCreate(userId, CREATE, key, hash) == 1;
            IdempotencyRecord record = idempotency.findForUpdate(userId, CREATE, key).orElseThrow();
            return claimed ? reject(record, failure) : replay(record, hash);
        });
        return outcome.unwrap();
    }

    private static ReservationException reservationConstraintConflict(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                if ("ex_reservation_overlap".equals(violation.getConstraintName())) {
                    return overlap();
                }
                if ("uq_reservations_point_in_use".equals(violation.getConstraintName())) {
                    return pointInUse();
                }
            }
        }
        return null;
    }

    private CreateOutcome createUnderLock(Long userId, UUID key, CreateReservationRequest request,
                                          PointDto point, String hash) {
        boolean claimed = idempotency.claimCreate(userId, CREATE, key, hash) == 1;
        IdempotencyRecord record = idempotency.findForUpdate(userId, CREATE, key).orElseThrow();
        if (!claimed) {
            return replay(record, hash);
        }

        Long pointId = request.chargingPointId();
        pointLocks.insertIfAbsent(pointId);
        pointLocks.findByIdForUpdate(pointId).orElseThrow();
        Instant now = clock.instant();
        validateSlot(request.startTime(), request.endTime(), now);
        if (reservations.existsByChargingPointIdAndStatus(pointId, ReservationStatus.IN_USE)) {
            return reject(record, pointInUse());
        }
        if (reservations.countActiveConfirmedOverlaps(pointId, request.startTime(), request.endTime(), now) > 0) {
            return reject(record, overlap());
        }

        Reservation reservation = new Reservation();
        reservation.setUserId(userId);
        reservation.setStationId(point.stationId());
        reservation.setChargingPointId(pointId);
        reservation.setStartTime(request.startTime());
        reservation.setEndTime(request.endTime());
        reservation.setStatus(ReservationStatus.CONFIRMED);
        reservation.setPricePerKwh(point.pricePerKwh());
        reservation.setCurrency(point.currency());
        reservation.setPowerKw(point.powerKw());
        reservations.saveAndFlush(reservation);

        ReservationDto result = ReservationMapper.toDto(reservation, now);
        record.setReservationId(result.id());
        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setResponseStatus(201);
        record.setResponseLocation("/api/reservations/" + result.id());
        record.setResponseBody(json.writeValueAsString(result));
        return new CreateOutcome(result, null);
    }

    private CreateOutcome reject(IdempotencyRecord record, ReservationException failure) {
        switch (failure.getErrorCode()) {
            case POINT_UNAVAILABLE, POINT_IN_USE, RESERVATION_OVERLAP -> {
                StoredConflict conflict = new StoredConflict(failure.getErrorCode(), failure.getMessage());
                record.setStatus(IdempotencyStatus.FAILED);
                record.setResponseStatus(409);
                record.setResponseBody(json.writeValueAsString(conflict));
                return new CreateOutcome(null, failure);
            }
            default -> throw failure;
        }
    }

    private CreateOutcome replay(IdempotencyRecord record, String hash) {
        if (!hash.equals(record.getRequestHash())) {
            throw new ReservationException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "The idempotency key was used for a different request.");
        }
        if (record.getResponseBody() != null) {
            if (record.getStatus() == IdempotencyStatus.COMPLETED) {
                return new CreateOutcome(json.readValue(record.getResponseBody(), ReservationDto.class), null);
            }
            if (record.getStatus() == IdempotencyStatus.FAILED && Integer.valueOf(409).equals(record.getResponseStatus())) {
                StoredConflict failure = json.readValue(record.getResponseBody(), StoredConflict.class);
                return new CreateOutcome(null, new ReservationException(failure.code(), failure.message()));
            }
        }
        throw new ReservationException(ErrorCode.DEPENDENCY_UNAVAILABLE, "The previous request has no completed response.");
    }

    private record StoredConflict(ErrorCode code, String message) {
    }

    private record CreateOutcome(ReservationDto reservation, ReservationException failure) {
        ReservationDto unwrap() {
            if (failure != null) {
                throw failure;
            }
            return reservation;
        }
    }

    private static ReservationException overlap() {
        return new ReservationException(ErrorCode.RESERVATION_OVERLAP, "The time slot overlaps an existing reservation.");
    }

    private static ReservationException pointInUse() {
        return new ReservationException(ErrorCode.POINT_IN_USE, "The charging point is in use.");
    }

    private static String hashRequest(CreateReservationRequest request) {
        String canonical = request.chargingPointId() + "|" + request.startTime() + "|" + request.endTime();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    public AvailabilityDto checkAvailability(Long userId, Long pointId, Instant start, Instant end) {
        validateSlot(start, end, clock.instant());
        PointDto point = stationClient.getPoint(pointId);
        Instant now = clock.instant();
        validateSlot(start, end, now);
        if (point.status() != PointStatus.AVAILABLE) {
            return new AvailabilityDto(pointId, start, end, false, AvailabilityReason.POINT_UNAVAILABLE);
        }
        if (reservations.existsByChargingPointIdAndStatus(pointId, ReservationStatus.IN_USE)) {
            return new AvailabilityDto(pointId, start, end, false, AvailabilityReason.POINT_IN_USE);
        }
        if (reservations.countActiveConfirmedOverlaps(pointId, start, end, now) > 0) {
            return new AvailabilityDto(pointId, start, end, false, AvailabilityReason.RESERVATION_OVERLAP);
        }
        return new AvailabilityDto(pointId, start, end, true, null);
    }

    @Transactional(readOnly = true)
    public List<ReservationDto> listMine(Long userId) {
        Instant now = clock.instant();
        return reservations.findByUserIdOrderByCreatedAtDescIdDesc(userId).stream()
                .map(reservation -> ReservationMapper.toDto(reservation, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReservationDto getMine(Long userId, Long id) {
        Reservation reservation = reservations.findById(id)
                .orElseThrow(ReservationService::notFound);
        requireOwner(reservation, userId);
        return ReservationMapper.toDto(reservation, clock.instant());
    }

    @Transactional
    public ReservationDto cancel(Long userId, Long id) {
        Reservation reservation = lockReservation(id);
        requireOwner(reservation, userId);

        Instant now = clock.instant();
        ReservationStatus status = ReservationMapper.effectiveStatus(reservation, now);
        if (status == ReservationStatus.CANCELLED) {
            return ReservationMapper.toDto(reservation, now);
        }
        if (status != ReservationStatus.CONFIRMED) {
            throw new ReservationException(ErrorCode.INVALID_RESERVATION_STATE,
                    "The reservation cannot be cancelled in its current state.");
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservations.flush();
        return ReservationMapper.toDto(reservation, now);
    }

    @Transactional(readOnly = true)
    public ChargeGrantDto validateForCharging(Long userId, Long id) {
        Reservation reservation = reservations.findById(id).orElseThrow(ReservationService::notFound);
        requireOwner(reservation, userId);
        requireStartable(reservation, clock.instant());
        return ReservationMapper.toGrant(reservation);
    }

    @Transactional
    public ChargeGrantDto startCharging(Long userId, Long id, Long chargingSessionId) {
        Reservation reservation = lockReservation(id);
        requireOwner(reservation, userId);
        if (abortedStarts.existsById(new AbortedStartAttemptId(id, chargingSessionId))) {
            throw new ReservationException(ErrorCode.START_ABORTED, "This charging start was aborted.");
        }
        if (reservation.getStatus() == ReservationStatus.IN_USE) {
            requireSession(reservation, chargingSessionId);
            return ReservationMapper.toGrant(reservation);
        }
        Instant now = clock.instant();
        requireStartable(reservation, now);
        reservation.setStatus(ReservationStatus.IN_USE);
        reservation.setChargingSessionId(chargingSessionId);
        reservation.setChargingStartedAt(now.truncatedTo(ChronoUnit.MICROS));
        return ReservationMapper.toGrant(reservation);
    }

    @Transactional
    public ReservationDto completeCharging(Long id, Long chargingSessionId) {
        Reservation reservation = lockReservation(id);
        ReservationStatus status = reservation.getStatus();
        if (status != ReservationStatus.IN_USE && status != ReservationStatus.COMPLETED) {
            throw new ReservationException(ErrorCode.INVALID_RESERVATION_STATE, "The reservation has no active or completed charge.");
        }
        requireSession(reservation, chargingSessionId);
        if (status == ReservationStatus.IN_USE) {
            reservation.setStatus(ReservationStatus.COMPLETED);
            reservations.flush();
        }
        return ReservationMapper.toDto(reservation, clock.instant());
    }

    @Transactional
    public StartResolutionDto resolveStart(Long id, Long chargingSessionId) {
        Reservation reservation = lockReservation(id);
        if (chargingSessionId.equals(reservation.getChargingSessionId())) {
            return new StartResolutionDto(StartOutcome.CLAIMED, ReservationMapper.toGrant(reservation));
        }
        AbortedStartAttemptId attemptId = new AbortedStartAttemptId(id, chargingSessionId);
        if (!abortedStarts.existsById(attemptId)) {
            abortedStarts.save(new AbortedStartAttempt(id, chargingSessionId));
        }
        return new StartResolutionDto(StartOutcome.ABORTED, null);
    }

    @Transactional
    public int expireDueReservations(Instant now, int batchSize) {
        if (batchSize < 1) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        return reservations.expireDue(now, batchSize);
    }

    private Reservation lockReservation(Long id) {
        Long pointId = reservations.findChargingPointId(id).orElseThrow(ReservationService::notFound);
        pointLocks.insertIfAbsent(pointId);
        pointLocks.findByIdForUpdate(pointId).orElseThrow();
        return reservations.findByIdForUpdate(id).orElseThrow(ReservationService::notFound);
    }

    private void requireStartable(Reservation reservation, Instant now) {
        if (ReservationMapper.effectiveStatus(reservation, now) != ReservationStatus.CONFIRMED) {
            throw new ReservationException(ErrorCode.INVALID_RESERVATION_STATE, "The reservation is not confirmed.");
        }
        if (now.isBefore(reservation.getStartTime())) {
            throw new ReservationException(ErrorCode.OUTSIDE_RESERVATION_WINDOW, "The reservation window is closed.");
        }
        if (reservations.existsByChargingPointIdAndStatus(reservation.getChargingPointId(), ReservationStatus.IN_USE)) {
            throw new ReservationException(ErrorCode.POINT_IN_USE, "The charging point is in use.");
        }
    }

    private static void requireSession(Reservation reservation, Long sessionId) {
        if (!sessionId.equals(reservation.getChargingSessionId())) {
            throw new ReservationException(ErrorCode.SESSION_MISMATCH, "The charging session does not match.");
        }
    }

    private static void validateSlot(Instant start, Instant end, Instant now) {
        if (start == null || end == null || start.isBefore(now) || !end.isAfter(start)
                || Duration.between(start, end).compareTo(Duration.ofHours(2)) > 0
                || Duration.between(now, start).compareTo(Duration.ofDays(14)) > 0) {
            throw new ReservationException(ErrorCode.INVALID_REQUEST, "Invalid reservation time slot.");
        }
    }

    private static void requireOwner(Reservation reservation, Long userId) {
        if (!reservation.getUserId().equals(userId)) {
            throw new ReservationException(ErrorCode.FORBIDDEN, "The reservation belongs to another user.");
        }
    }

    private static ReservationException notFound() {
        return new ReservationException(ErrorCode.NOT_FOUND, "Reservation not found.");
    }
}