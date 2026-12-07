package edu.comp301.ev.station.api.dto;

import edu.comp301.ev.station.domain.ChargingPoint;
import edu.comp301.ev.station.domain.ConnectorType;
import edu.comp301.ev.station.domain.PointStatus;
import java.math.BigDecimal;

public record PointDto(
        Long id,
        Long stationId,
        ConnectorType connectorType,
        BigDecimal powerKw,
        PointStatus status,
        boolean available,
        BigDecimal pricePerKwh,
        String currency
) {
    public static PointDto from(ChargingPoint cp) {
        return new PointDto(
                cp.getId(),
                cp.getStation().getId(),
                cp.getConnectorType(),
                cp.getPowerKw(),
                cp.getStatus(),
                cp.isAvailable(),
                cp.getPricePerKwh(),
                cp.getCurrency()
        );
    }
}
