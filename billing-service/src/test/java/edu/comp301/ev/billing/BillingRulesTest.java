package edu.comp301.ev.billing;

import com.rabbitmq.client.Channel;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.dao.TransientDataAccessResourceException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BillingRulesTest {
    private static final UUID EVENT_ID = UUID.fromString("28dd5c78-6eef-42b2-b23e-5f933682201f");
    private static final Instant START = Instant.parse("2026-12-10T14:00:00Z");
    private final BillingService service = mock(BillingService.class);
    private final Channel channel = mock(Channel.class);
    private final JsonMapper json = new JsonMapper();
    private final BillingEventListener listener = new BillingEventListener(service, json);

    @Test
    void amountUsesDecimalHalfUp() {
        assertEquals(new BigDecimal("82.50"), BillingService.amount(new BigDecimal("11.000"), new BigDecimal("7.5000")));
        assertEquals(new BigDecimal("0.01"), BillingService.amount(new BigDecimal("0.001"), new BigDecimal("5")));
    }

    @Test
    void acknowledgesOnlyAfterBillingReturns() throws Exception {
        var event = event(1800);
        deliver(event);
        var order = inOrder(service, channel);
        order.verify(service).createBillFromEvent(event);
        order.verify(channel).basicAck(8, false);
    }

    @Test
    void rejectsMalformedMeasurementWithoutTouchingTheDatabase() throws Exception {
        deliver(event(1801));
        verifyNoInteractions(service);
        verify(channel).basicReject(8, false);
    }

    @Test
    void retriesTransientDatabaseErrorThreeTimesThenDeadLetters() throws Exception {
        var event = event(1800);
        when(service.createBillFromEvent(event)).thenThrow(new TransientDataAccessResourceException("test"));
        deliver(event);
        verify(service, times(3)).createBillFromEvent(event);
        verify(channel).basicReject(8, false);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }

    private void deliver(ChargingSessionCompleted event) throws Exception {
        var msg = MessageBuilder.withBody(json.writeValueAsBytes(event)).setMessageId(EVENT_ID.toString())
                .setContentType("application/json").build();
        msg.getMessageProperties().setDeliveryTag(8);
        listener.onCompleted(msg, channel);
    }

    private ChargingSessionCompleted event(long seconds) {
        return new ChargingSessionCompleted(EVENT_ID, "ChargingSessionCompleted", 1, START.plusSeconds(1800),
                new ChargingSessionCompleted.Data(301L, 201L, 10L, 1L, 101L, START, START.plusSeconds(1800),
                        seconds, new BigDecimal("11.125"), new BigDecimal("7.5123"), "TRY"));
    }
}
