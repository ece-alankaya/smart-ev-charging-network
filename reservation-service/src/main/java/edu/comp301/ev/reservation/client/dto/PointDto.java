package edu.comp301.ev.reservation.client.dto;

import java.math.BigDecimal;

public record PointDto(

        Long id,
        Long stationId,
        ConnectorType connectorType,
        BigDecimal powerKw,
        PointStatus status,
        Boolean available,
        BigDecimal pricePerKwh,
        String currency

) {
}