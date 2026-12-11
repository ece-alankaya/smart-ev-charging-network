package edu.comp301.ev.billing;

import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class BillingEventListener {
    static final String QUEUE = "billing.charging-completed.v1";
    static final String DLQ = "billing.charging-completed.dlq";
    static final String FAILED_KEY = "charging.session.completed.failed.v1";
    private static final Logger log = LoggerFactory.getLogger(BillingEventListener.class);
    private final BillingService billing;
    private final JsonMapper json;

    BillingEventListener(BillingService billing, JsonMapper json) {
        this.billing = billing;
        this.json = json;
    }

    @RabbitListener(queues = QUEUE)
    void onCompleted(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        ChargingSessionCompleted event;
        try {
            event = json.readValue(message.getBody(), ChargingSessionCompleted.class);
            if (event == null || !"application/json".equals(message.getMessageProperties().getContentType())) {
                throw new IllegalArgumentException("Expected a JSON completion event");
            }
            event.validate();
            if (!event.eventId().toString().equals(message.getMessageProperties().getMessageId())) {
                throw new IllegalArgumentException("Message ID differs from event ID");
            }
        } catch (JacksonException | IllegalArgumentException failure) {
            log.warn("Dead-lettering invalid charging event ({})", failure.getClass().getSimpleName());
            channel.basicReject(tag, false);
            return;
        }

        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                billing.createBillFromEvent(event);
            } catch (TransientDataAccessException | RecoverableDataAccessException | CannotCreateTransactionException failure) {
                if (attempt == 3 || !waitBeforeRetry(attempt)) {
                    log.error("Billing database unavailable for event {}", event.eventId());
                    channel.basicReject(tag, false);
                    return;
                }
                continue;
            } catch (RuntimeException failure) {
                log.error("Dead-lettering event {} ({})", event.eventId(), failure.getClass().getSimpleName());
                channel.basicReject(tag, false);
                return;
            }
            channel.basicAck(tag, false);
            return;
        }
    }

    private boolean waitBeforeRetry(int attempt) {
        try {
            Thread.sleep(200L * attempt);
            return true;
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

@Configuration
class BillingRabbitConfiguration {
    @Bean
    Declarables billingTopology() {
        var events = new TopicExchange("ev.charging.events", true, false);
        var deadLetters = new DirectExchange("ev.charging.dlx", true, false);
        var billing = QueueBuilder.durable(BillingEventListener.QUEUE).deadLetterExchange(deadLetters.getName())
                .deadLetterRoutingKey(BillingEventListener.FAILED_KEY).build();
        var dlq = QueueBuilder.durable(BillingEventListener.DLQ).build();
        return new Declarables(events, deadLetters, billing, dlq,
                BindingBuilder.bind(billing).to(events).with("charging.session.completed.v1"),
                BindingBuilder.bind(dlq).to(deadLetters).with(BillingEventListener.FAILED_KEY));
    }
}
