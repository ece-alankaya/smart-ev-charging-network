package edu.comp301.ev.station.api.dto;

import edu.comp301.ev.station.domain.Station;
import java.math.BigDecimal;
import java.util.List;

public record StationDto(
        Long id,
        String name,
        String city,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String imageKey,
        List<PointDto> chargingPoints
) {
    public static StationDto from(Station s) {
        return new StationDto(
                s.getId(),
                s.getName(),
                s.getCity(),
                s.getAddress(),
                s.getLatitude(),
                s.getLongitude(),
                s.getImageKey(),
                s.getChargingPoints().stream().map(PointDto::from).toList()
        );
    }
}
