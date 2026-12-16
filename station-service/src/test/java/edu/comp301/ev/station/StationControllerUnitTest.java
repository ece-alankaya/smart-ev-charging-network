package edu.comp301.ev.station;

import edu.comp301.ev.station.api.StationController;
import edu.comp301.ev.station.domain.ChargingPoint;
import edu.comp301.ev.station.domain.ConnectorType;
import edu.comp301.ev.station.domain.Station;
import edu.comp301.ev.station.exception.StationException;
import edu.comp301.ev.station.persistence.ChargingPointRepository;
import edu.comp301.ev.station.persistence.StationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StationControllerUnitTest {
    private final StationRepository stations = mock(StationRepository.class);
    private final ChargingPointRepository points = mock(ChargingPointRepository.class);
    private final StationController controller = new StationController(stations, points);

    @Test
    void connectorAndAvailabilityMustMatchTheSamePoint() {
        Station matching = station(1L);
        Station split = station(2L);
        ChargingPoint availableCcs = point(matching, ConnectorType.CCS, true);
        ChargingPoint unavailableCcs = point(split, ConnectorType.CCS, false);
        ChargingPoint availableType2 = point(split, ConnectorType.TYPE_2, true);
        when(matching.getChargingPoints()).thenReturn(List.of(availableCcs));
        when(split.getChargingPoints()).thenReturn(List.of(unavailableCcs, availableType2));
        when(stations.findAllWithPoints()).thenReturn(List.of(matching, split));

        var result = controller.listStations(null, "CCS", "true");

        assertEquals(1, result.size());
        assertEquals(Long.valueOf(1L), result.getFirst().id());
        assertTrue(result.getFirst().chargingPoints().getFirst().available());
        verify(stations).findAllWithPoints();
        verifyNoInteractions(points);
    }

    @Test
    void invalidFiltersFailBeforeRepositoryAccess() {
        var connectorError = assertThrows(StationException.class,
                () -> controller.listStations(null, "INVALID", "true"));
        var availabilityError = assertThrows(StationException.class,
                () -> controller.listStations(null, "CCS", "yes"));

        assertEquals(HttpStatus.BAD_REQUEST, connectorError.getStatus());
        assertEquals("INVALID_REQUEST", connectorError.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, availabilityError.getStatus());
        assertEquals("INVALID_REQUEST", availabilityError.getCode());
        verifyNoInteractions(stations, points);
    }

    private Station station(long id) {
        Station station = mock(Station.class);
        when(station.getId()).thenReturn(id);
        return station;
    }

    private ChargingPoint point(Station station, ConnectorType connector, boolean available) {
        ChargingPoint point = mock(ChargingPoint.class);
        when(point.getStation()).thenReturn(station);
        when(point.getConnectorType()).thenReturn(connector);
        when(point.isAvailable()).thenReturn(available);
        return point;
    }
}
