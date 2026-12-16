package edu.comp301.ev.billing;

import java.math.BigDecimal;
import java.time.Instant;

public record BillDto(long id, long sessionId, long reservationId, long userId, BigDecimal energyKwh,
                      BigDecimal pricePerKwh, BigDecimal amount, String currency, String status,
                      Instant createdAt, Instant paidAt) {}
