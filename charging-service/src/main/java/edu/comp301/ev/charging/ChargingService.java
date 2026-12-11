package edu.comp301.ev.charging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
class ChargingService {
    private static final Logger log = LoggerFactory.getLogger(ChargingService.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ReservationClient reservation;
    private final ChargingSessionRepository sessions;
    private final JsonMapper json;
    private final Clock clock;

    ChargingService(JdbcTemplate db, PlatformTransactionManager manager, ReservationClient reservation,
                    ChargingSessionRepository sessions, JsonMapper json, Clock clock) {
        this.db = db;
        this.tx = new TransactionTemplate(manager);
        this.reservation = reservation;
        this.sessions = sessions;
        this.json = json;
        this.clock = clock;
    }

    Result start(long userId, UUID key, long reservationId, String token) {
        Request request = new Request(userId, "START", key, reservationId);
        Result previous = replay(request);
        if (previous != null) {
            return previous;
        }
        ReservationClient.Grant grant;
        try {
            grant = reservation.validate(reservationId, token);
            verifyGrant(grant, userId, reservationId);
        } catch (ApiFailure failure) {
            Result concurrent = replay(request);
            if (concurrent != null) {
                return concurrent;
            }
            throw failure;
        }
        Result accepted = tx.execute(status -> {
            lockRequest(request);
            Result existing = replay(request);
            if (existing != null) {
                return existing;
            }
            Instant now = now();
            List<Long> inserted = db.query("""
                    INSERT INTO charging_sessions(reservation_id, user_id, station_id, charging_point_id,
                        status, price_per_kwh, currency, power_kw, created_at, request_id, next_attempt_at,
                        lease_token, lease_until)
                    VALUES (?, ?, ?, ?, 'STARTING', ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (reservation_id) WHERE status <> 'FAILED' DO NOTHING RETURNING id
                    """, (rs, row) -> rs.getLong(1), reservationId, userId, grant.stationId(), grant.chargingPointId(),
                    grant.pricePerKwh(), grant.currency(), grant.powerKw(), ts(now), MDC.get("requestId"),
                    ts(now), key, ts(now.plusSeconds(15)));
            if (inserted.isEmpty()) {
                throw new ApiFailure(409, "SESSION_ALREADY_EXISTS");
            }
            long id = inserted.getFirst();
            track(request, id);
            return new Result(load(id, false).session(), 202, true);
        });
        if (!accepted.claimed()) {
            return accepted;
        }
        Job job = new Job(accepted.session(), key, 0, MDC.get("requestId"));
        try {
            activate(job, reservation.start(reservationId, job.session().id(), token));
        } catch (ApiFailure failure) {
            if (failure.status == 403 || failure.status == 404 || failure.status == 409) {
                failStart(job, failure.status, failure.code);
            } else {
                defer(job, false);
            }
        } catch (org.springframework.dao.DataAccessException failure) {
            log.warn("Session {} start will be reconciled after its lease", job.session().id());
            return new Result(job.session(), 202, false);
        }
        return replay(request);
    }

    Result stop(long userId, long id, UUID key) {
        Request request = new Request(userId, "STOP", key, id);
        Result accepted = tx.execute(status -> {
            lockRequest(request);
            Result existing = replay(request);
            if (existing != null) {
                return existing;
            }
            SessionDto session = owned(load(id, true).session(), userId);
            switch (session.status()) {
                case "COMPLETED" -> {
                    track(request, id);
                    snapshot(id, "STOP", session);
                    return new Result(session, 200, false);
                }
                case "STOPPING" -> {
                    track(request, id);
                    return new Result(session, 202, false);
                }
                case "ACTIVE" -> {
                    Row row = load(id, false);
                    Instant ended = now();
                    if (ended.isBefore(session.startedAt())) {
                        ended = session.startedAt();
                    }
                    long seconds = Duration.between(session.startedAt(), ended).getSeconds();
                    db.update("""
                            UPDATE charging_sessions SET status='STOPPING', ended_at=?, duration_seconds=?,
                              energy_kwh=?, attempt_count=0, next_attempt_at=?, lease_token=?, lease_until=?, request_id=?
                            WHERE id=?
                            """, ts(ended), seconds, energy(row.powerKw(), seconds), ts(now()), key,
                            ts(now().plusSeconds(15)), MDC.get("requestId"), id);
                    track(request, id);
                    return new Result(load(id, false).session(), 202, true);
                }
                default -> throw new ApiFailure(409, "INVALID_SESSION_STATE");
            }
        });
        if (!accepted.claimed()) {
            return accepted;
        }
        try {
            complete(new Job(accepted.session(), key, 0, MDC.get("requestId")));
        } catch (org.springframework.dao.DataAccessException failure) {
            log.warn("Session {} completion will retry after its lease", id);
            return new Result(accepted.session(), 202, false);
        }
        return replay(request);
    }

    SessionDto getMine(long userId, long id) {
        return owned(sessions.findById(id).orElseThrow(() -> new ApiFailure(404, "NOT_FOUND")).dto(), userId);
    }

    List<SessionDto> listMine(long userId) {
        return sessions.findByUserIdOrderByCreatedAtDescIdDesc(userId).stream().map(ChargingSession::dto).toList();
    }

    void recoverPending(int batchSize) {
        for (int index = 0; index < batchSize; index++) {
            Job job = claim();
            if (job == null) {
                return;
            }
            try (var context = MDC.putCloseable("requestId", job.requestId())) {
                if ("STOPPING".equals(job.session().status())) {
                    complete(job);
                } else {
                    resolve(job);
                }
            } catch (org.springframework.dao.DataAccessException failure) {
                log.warn("Cannot persist recovery result for session {}", job.session().id());
            }
        }
    }

    private Job claim() {
        UUID lease = UUID.randomUUID();
        Instant now = now();
        return db.query("""
                UPDATE charging_sessions SET lease_token=?, lease_until=?
                WHERE id=(SELECT id FROM charging_sessions WHERE status IN ('STARTING','STOPPING')
                    AND next_attempt_at <= ? AND (lease_until IS NULL OR lease_until <= ?)
                    ORDER BY next_attempt_at,id LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING *
                """, (rs, row) -> new Job(map(rs), lease, rs.getInt("attempt_count"), rs.getString("request_id")),
                lease, ts(now.plusSeconds(15)), ts(now), ts(now)).stream().findFirst().orElse(null);
    }

    private void resolve(Job job) {
        try {
            var result = reservation.resolveStart(job.session().reservationId(), job.session().id());
            switch (result.outcome() == null ? "" : result.outcome()) {
                case "CLAIMED" -> activate(job, result.grant());
                case "ABORTED" -> failStart(job, 409, "START_NOT_CONFIRMED");
                default -> defer(job, false);
            }
        } catch (ApiFailure failure) {
            defer(job, failure.status != 503);
        }
    }

    private void activate(Job job, ReservationClient.Grant grant) {
        var session = job.session();
        verifyGrant(grant, session.userId(), session.reservationId());
        if (grant.chargingSessionId() == null || grant.chargingSessionId() != session.id()
                || grant.chargingStartedAt() == null || grant.stationId() != session.stationId()
                || grant.chargingPointId() != session.chargingPointId()) {
            throw new ApiFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        tx.executeWithoutResult(txStatus -> {
            int changed = db.update("""
                    UPDATE charging_sessions SET status='ACTIVE', started_at=?, next_attempt_at=NULL,
                       lease_token=NULL, lease_until=NULL WHERE id=? AND status='STARTING' AND lease_token=?
                    """, ts(grant.chargingStartedAt()), session.id(), job.lease());
            if (changed != 0) {
                snapshot(session.id(), "START", load(session.id(), false).session());
            }
        });
    }

    private void failStart(Job job, int status, String code) {
        db.update("""
                UPDATE charging_sessions SET status='FAILED', failure_code=?, failure_status=?,
                  next_attempt_at=NULL, lease_token=NULL, lease_until=NULL
                WHERE id=? AND status='STARTING' AND lease_token=?
                """, code, status, job.session().id(), job.lease());
    }

    private void complete(Job job) {
        SessionDto session = job.session();
        try {
            reservation.complete(session.reservationId(), session.id());
        } catch (ApiFailure failure) {
            defer(job, failure.status != 503);
            return;
        }
        tx.executeWithoutResult(txStatus -> {
            int changed = db.update("""
                    UPDATE charging_sessions SET status='COMPLETED', next_attempt_at=NULL,
                        lease_token=NULL, lease_until=NULL WHERE id=? AND status='STOPPING' AND lease_token=?
                    """, session.id(), job.lease());
            if (changed != 0) {
                SessionDto completed = load(session.id(), false).session();
                snapshot(session.id(), "STOP", completed);
                Instant now = now();
                var event = ChargingSessionCompleted.from(completed, now);
                db.update("""
                        INSERT INTO outbox_events(event_id,session_id,payload,request_id,next_attempt_at,created_at)
                        VALUES (?,?,CAST(? AS jsonb),?,?,?)
                        """, event.eventId(), session.id(), json.writeValueAsString(event), job.requestId(),
                        ts(now), ts(now));
            }
        });
    }

    private void defer(Job job, boolean permanent) {
        int attempt = job.attempt() + 1;
        boolean parked = permanent || attempt >= 10;
        int delay = switch (attempt) {
            case 1 -> 2;
            case 2 -> 10;
            case 3 -> 30;
            default -> 120;
        };
        int changed = db.update("""
                UPDATE charging_sessions SET attempt_count=?, next_attempt_at=?, lease_token=NULL, lease_until=NULL
                WHERE id=? AND status=? AND lease_token=?
                """, attempt, parked ? null : ts(now().plusSeconds(delay)), job.session().id(),
                job.session().status(), job.lease());
        if (parked && changed != 0) {
            log.error("Parked reservation synchronization for session {} ({})", job.session().id(),
                    job.session().status());
        }
    }

    private void lockRequest(Request request) {
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                rs -> {}, request.userId() + ":" + request.operation() + ":" + request.key());
    }

    private void track(Request request, long id) {
        db.update("""
                INSERT INTO idempotency_records(user_id,operation,request_key,resource_id,session_id)
                VALUES (?,?,?,?,?)
                """, request.userId(), request.operation(), request.key(), request.resourceId(), id);
    }

    private Result replay(Request request) {
        return db.query("""
                SELECT i.resource_id, i.response, s.* FROM idempotency_records i
                JOIN charging_sessions s ON i.session_id=s.id WHERE i.user_id=? AND i.operation=? AND i.request_key=?
                """, (rs, row) -> {
                    if (rs.getLong("resource_id") != request.resourceId()) {
                        throw new ApiFailure(409, "IDEMPOTENCY_KEY_REUSED");
                    }
                    String response = rs.getString("response");
                    if (response != null) {
                        return new Result(json.readValue(response, SessionDto.class),
                                "START".equals(request.operation()) ? 201 : 200, false);
                    }
                    SessionDto session = map(rs);
                    if ("FAILED".equals(session.status())) {
                        throw new ApiFailure(rs.getInt("failure_status"), session.failureCode());
                    }
                    return new Result(session, 202, false);
                }, request.userId(), request.operation(), request.key()).stream().findFirst().orElse(null);
    }

    private void snapshot(long id, String operation, SessionDto response) {
        db.update("UPDATE idempotency_records SET response=? WHERE session_id=? AND operation=? AND response IS NULL",
                json.writeValueAsString(response), id, operation);
    }

    private Row load(long id, boolean lock) {
        return db.query("SELECT * FROM charging_sessions WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new Row(map(rs), rs.getBigDecimal("power_kw")), id).stream().findFirst()
                .orElseThrow(() -> new ApiFailure(404, "NOT_FOUND"));
    }

    private static SessionDto map(ResultSet rs) throws SQLException {
        return new SessionDto(rs.getLong("id"), rs.getLong("reservation_id"), rs.getLong("user_id"),
                rs.getLong("station_id"), rs.getLong("charging_point_id"), rs.getString("status"),
                instant(rs, "started_at"), instant(rs, "ended_at"), rs.getObject("duration_seconds", Long.class),
                rs.getBigDecimal("energy_kwh"), rs.getBigDecimal("price_per_kwh"), rs.getString("currency"),
                rs.getString("failure_code"), instant(rs, "created_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static SessionDto owned(SessionDto session, long userId) {
        if (session.userId() != userId) {
            throw new ApiFailure(403, "FORBIDDEN");
        }
        return session;
    }

    private static void verifyGrant(ReservationClient.Grant grant, long userId, long id) {
        if (grant == null || grant.userId() != userId || grant.reservationId() != id
                || grant.stationId() <= 0 || grant.chargingPointId() <= 0 || grant.powerKw() == null
                || grant.powerKw().signum() <= 0 || grant.pricePerKwh() == null || grant.pricePerKwh().signum() < 0
                || grant.currency() == null || !grant.currency().matches("[A-Z]{3}")) {
            throw new ApiFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    static BigDecimal energy(BigDecimal power, long seconds) {
        return power.multiply(BigDecimal.valueOf(seconds)).divide(BigDecimal.valueOf(3600), 3, RoundingMode.HALF_UP);
    }

    record Result(SessionDto session, int status, boolean claimed) {}
    private record Request(long userId, String operation, UUID key, long resourceId) {}
    private record Job(SessionDto session, UUID lease, int attempt, String requestId) {}
    private record Row(SessionDto session, BigDecimal powerKw) {}
}
