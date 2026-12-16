package edu.comp301.ev.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
class BillingService {
    private final BillingRepository bills;
    private final JdbcTemplate db;
    private final JsonMapper json;
    private final Clock clock;

    BillingService(BillingRepository bills, JdbcTemplate db, JsonMapper json, Clock clock) {
        this.bills = bills;
        this.db = db;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public BillDto createBillFromEvent(ChargingSessionCompleted event) {
        event.validate();
        var data = event.data().normalized();
        String businessHash = hash(data);
        String payloadHash = hash(new ChargingSessionCompleted(event.eventId(), event.eventType(),
                event.schemaVersion(), event.occurredAt(), data));
        lock("event:" + event.eventId());
        var recorded = db.query("""
                SELECT session_id,payload_hash FROM processed_events WHERE event_id=?
                """, (rs, row) -> new Processed(rs.getLong("session_id"), rs.getString("payload_hash")),
                event.eventId()).stream().findFirst();
        if (recorded.isPresent()) {
            var previous = recorded.get();
            if (previous.sessionId() != data.sessionId() || !previous.hash().equals(payloadHash)) {
                throw new IllegalArgumentException("Conflicting reuse of event ID");
            }
            return bills.findBySessionId(data.sessionId()).orElseThrow().dto();
        }
        lock("session:" + data.sessionId());
        Bill bill = bills.findBySessionId(data.sessionId()).orElseGet(() -> create(data, businessHash));
        if (!bill.businessHash.equals(businessHash)) {
            throw new IllegalArgumentException("Conflicting completion for session");
        }
        db.update("""
                INSERT INTO processed_events(event_id,session_id,payload_hash,processed_at) VALUES (?,?,?,?)
                """, event.eventId(), data.sessionId(), payloadHash, Timestamp.from(now()));
        return bill.dto();
    }

    private Bill create(ChargingSessionCompleted.Data data, String hash) {
        Bill bill = new Bill();
        bill.sessionId = data.sessionId();
        bill.reservationId = data.reservationId();
        bill.userId = data.userId();
        bill.energyKwh = data.energyKwh();
        bill.pricePerKwh = data.pricePerKwh();
        bill.amount = amount(data.energyKwh(), data.pricePerKwh());
        bill.currency = data.currency();
        bill.status = "UNPAID";
        bill.createdAt = now();
        bill.businessHash = hash;
        return bills.save(bill);
    }

    @Transactional
    public BillDto pay(long userId, long billId, UUID key) {
        lock("payment:" + userId + ":" + key);
        var existing = db.query("SELECT bill_id FROM payment_requests WHERE user_id=? AND request_key=?",
                (rs, row) -> rs.getLong(1), userId, key).stream().findFirst();
        if (existing.isPresent() && existing.get() != billId) {
            throw new ApiFailure(409, "IDEMPOTENCY_KEY_REUSED");
        }
        Bill bill = checkedOwner(bills.findForUpdate(billId).orElseThrow(() -> new ApiFailure(404, "NOT_FOUND")), userId);
        if ("UNPAID".equals(bill.status)) {
            bill.paidAt = now();
            bill.status = "PAID";
            db.update("INSERT INTO payments(bill_id,amount,currency,status,paid_at) VALUES (?,?,?,'SUCCEEDED',?)",
                    bill.id, bill.amount, bill.currency, Timestamp.from(bill.paidAt));
        }
        if (existing.isEmpty()) {
            db.update("INSERT INTO payment_requests(user_id,request_key,bill_id) VALUES (?,?,?)", userId, key, billId);
        }
        return bill.dto();
    }

    BillDto getMine(long userId, long billId) {
        return checkedOwner(bills.findById(billId).orElseThrow(() -> new ApiFailure(404, "NOT_FOUND")), userId).dto();
    }

    BillDto getMineBySession(long userId, long sessionId) {
        return checkedOwner(bills.findBySessionId(sessionId).orElseThrow(() -> new ApiFailure(404, "NOT_FOUND")), userId).dto();
    }

    List<BillDto> listMine(long userId) {
        return bills.findByUserIdOrderByCreatedAtDescIdDesc(userId).stream().map(Bill::dto).toList();
    }

    private Bill checkedOwner(Bill bill, long userId) {
        if (bill.userId != userId) {
            throw new ApiFailure(403, "FORBIDDEN");
        }
        return bill;
    }

    private void lock(String key) {
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, key);
    }

    private String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    static BigDecimal amount(BigDecimal energy, BigDecimal rate) {
        return energy.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    private record Processed(long sessionId, String hash) {}
}
