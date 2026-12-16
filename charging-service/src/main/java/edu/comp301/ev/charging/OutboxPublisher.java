package edu.comp301.ev.charging;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

@Component
class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    static final String EXCHANGE = "ev.charging.events";
    static final String ROUTING_KEY = "charging.session.completed.v1";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    private final Clock clock;

    OutboxPublisher(JdbcTemplate db, RabbitTemplate rabbit, Clock clock) {
        this.db = db;
        this.rabbit = rabbit;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${charging.outbox.poll-ms:1000}", scheduler = "outboxScheduler")
    void publishPending() {
        for (int index = 0; index < 10; index++) {
            Pending event = claim();
            if (event == null) {
                return;
            }
            boolean confirmed = publish(event);
            if (confirmed) {
                db.update("""
                        UPDATE outbox_events SET status='PUBLISHED', published_at=?, lease_token=NULL,lease_until=NULL
                        WHERE event_id=? AND lease_token=?
                        """, Timestamp.from(clock.instant()), event.id(), event.lease());
            } else {
                retry(event);
                return;
            }
        }
    }

    private Pending claim() {
        var now = clock.instant();
        UUID lease = UUID.randomUUID();
        return db.query("""
                UPDATE outbox_events SET lease_token=?,lease_until=?
                WHERE event_id=(SELECT event_id FROM outbox_events WHERE status='PENDING'
                    AND next_attempt_at <= ? AND (lease_until IS NULL OR lease_until <= ?)
                    ORDER BY next_attempt_at,event_id LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING *
                """, (rs, row) -> new Pending(rs.getObject("event_id", UUID.class), rs.getString("payload"),
                rs.getString("request_id"), rs.getInt("attempt_count"), lease), lease, Timestamp.from(now.plusSeconds(20)),
                Timestamp.from(now), Timestamp.from(now)).stream().findFirst().orElse(null);
    }

    private boolean publish(Pending event) {
        var message = MessageBuilder.withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(event.id().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        if (event.requestId() != null) {
            message.setCorrelationId(event.requestId());
        }
        var confirmation = new CorrelationData(event.id().toString());
        try {
            rabbit.send(EXCHANGE, ROUTING_KEY, message.build(), confirmation);
            return confirmation.getFuture().get(4, TimeUnit.SECONDS).ack() && confirmation.getReturned() == null;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception failure) {
            log.warn("Outbox delivery {} unconfirmed ({})", event.id(), failure.getClass().getSimpleName());
            return false;
        }
    }

    private void retry(Pending event) {
        int attempts = event.attempts() + 1;
        boolean parked = attempts >= 10;
        long seconds = switch (attempts) {
            case 1 -> 2;
            case 2 -> 10;
            case 3 -> 30;
            default -> 120;
        };
        int changed = db.update("""
                UPDATE outbox_events SET status=?, attempt_count=?, next_attempt_at=?, lease_token=NULL,lease_until=NULL
                WHERE event_id=? AND lease_token=?
                """, parked ? "PARKED" : "PENDING", attempts,
                parked ? null : Timestamp.from(clock.instant().plusSeconds(seconds)), event.id(), event.lease());
        if (parked && changed != 0) {
            log.error("Parked outbox event {}", event.id());
        }
    }

    private record Pending(UUID id, String payload, String requestId, int attempts, UUID lease) {}
}

@Configuration
class ChargingJobsConfiguration {
    @Bean
    TopicExchange chargingExchange() {
        return new TopicExchange(OutboxPublisher.EXCHANGE, true, false);
    }

    @Bean
    ThreadPoolTaskScheduler reservationRecoveryScheduler() {
        return scheduler("reservation-recovery-");
    }

    @Bean
    ThreadPoolTaskScheduler outboxScheduler() {
        return scheduler("outbox-");
    }

    private ThreadPoolTaskScheduler scheduler(String name) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix(name);
        return scheduler;
    }
}
