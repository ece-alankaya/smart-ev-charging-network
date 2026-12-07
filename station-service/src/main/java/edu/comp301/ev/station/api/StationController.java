package edu.comp301.ev.station.api;

import edu.comp301.ev.station.api.dto.PointDto;
import edu.comp301.ev.station.api.dto.StationDto;
import edu.comp301.ev.station.domain.ConnectorType;
import edu.comp301.ev.station.domain.Station;
import edu.comp301.ev.station.exception.StationException;
import edu.comp301.ev.station.persistence.ChargingPointRepository;
import edu.comp301.ev.station.persistence.StationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class StationController {
    private final StationRepository stationRepository;
    private final ChargingPointRepository pointRepository;

    public StationController(StationRepository stationRepository, ChargingPointRepository pointRepository) {
        this.stationRepository = stationRepository;
        this.pointRepository = pointRepository;
    }

    @GetMapping("/api/stations")
    public List<StationDto> listStations(
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String connectorType,
            @RequestParam(required = false) String available
    ) {
        ConnectorType parsedConnector = null;
        if (connectorType != null && !connectorType.isBlank()) {
            try {
                parsedConnector = ConnectorType.valueOf(connectorType);
            } catch (IllegalArgumentException ex) {
                throw new StationException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Invalid station filter.");
            }
        }

        Boolean parsedAvailable = null;
        if (available != null && !available.isBlank()) {
            if (!available.equals("true") && !available.equals("false")) {
                throw new StationException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Invalid station filter.");
            }
            parsedAvailable = Boolean.parseBoolean(available);
        }

        String loc = (location == null || location.isBlank()) ? null : location.toLowerCase();
        ConnectorType finalConnector = parsedConnector;
        Boolean finalAvailable = parsedAvailable;

        return stationRepository.findAllWithPoints().stream()
                .filter(s -> loc == null
                        || s.getName().toLowerCase().contains(loc)
                        || s.getCity().toLowerCase().contains(loc)
                        || s.getAddress().toLowerCase().contains(loc))
                .filter(s -> (finalConnector == null && finalAvailable == null)
                        || s.getChargingPoints().stream().anyMatch(p ->
                        (finalConnector == null || p.getConnectorType() == finalConnector)
                                && (finalAvailable == null || p.isAvailable() == finalAvailable)))
                .map(StationDto::from)
                .toList();
    }

    @GetMapping("/api/stations/{id}")
    public StationDto getStation(@PathVariable Long id) {
        Station station = stationRepository.findByIdWithPoints(id)
                .orElseThrow(() -> new StationException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found."));
        return StationDto.from(station);
    }

    @GetMapping("/api/stations/{id}/charging-points")
    public List<PointDto> getStationPoints(@PathVariable Long id) {
        Station station = stationRepository.findByIdWithPoints(id)
                .orElseThrow(() -> new StationException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found."));
        return station.getChargingPoints().stream().map(PointDto::from).toList();
    }

    @GetMapping("/api/charging-points/{id}")
    public PointDto getPublicPoint(@PathVariable Long id) {
        return pointRepository.findById(id)
                .map(PointDto::from)
                .orElseThrow(() -> new StationException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found."));
    }

    @GetMapping("/internal/charging-points/{id}")
    public PointDto getInternalPoint(@PathVariable Long id) {
        return getPublicPoint(id);
    }
}
