package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.api.dto.AvailabilityReason;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.client.StationClient;
import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.client.dto.PointStatus;
import edu.comp301.ev.reservation.domain.Reservation;
import edu.comp301.ev.reservation.domain.ReservationStatus;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import edu.comp301.ev.reservation.persistence.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ReservationRulesTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");
    private final ReservationRepository repository = mock(ReservationRepository.class);
    private final StationClient station = mock(StationClient.class);
    private final ReservationService service = new ReservationService(repository, station,
            Clock.fixed(NOW, ZoneOffset.UTC), null, null, null, null, null);

    @BeforeEach
    void availablePoint() {
        when(station.getPoint(101L)).thenReturn(new PointDto(101L, 1L, null, null,
                PointStatus.AVAILABLE, true, null, "TRY"));
    }

    @Test
    void includesExactBoundariesAndRejectsAnExcess() {
        assertThat(service.checkAvailability(10L, 101L, NOW, NOW.plusSeconds(7200)).available()).isTrue();
        Instant maxStart = NOW.plusSeconds(14 * 86400L);
        assertThat(service.checkAvailability(10L, 101L, maxStart, maxStart.plusSeconds(60)).available()).isTrue();
        assertCode(() -> service.checkAvailability(10L, 101L, NOW, NOW.plusSeconds(7201)), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.checkAvailability(10L, 101L, maxStart.plusSeconds(1),
                maxStart.plusSeconds(60)), ErrorCode.INVALID_REQUEST);
    }

    @Test
    void expiredConfirmedAndPersistedExpiredReturnSameConflict() {
        Reservation reservation = new Reservation();
        reservation.setUserId(10L);
        reservation.setChargingPointId(101L);
        reservation.setStartTime(NOW.minusSeconds(60));
        reservation.setEndTime(NOW);
        when(repository.findById(201L)).thenReturn(Optional.of(reservation));

        reservation.setStatus(ReservationStatus.CONFIRMED);
        assertCode(() -> service.validateForCharging(10L, 201L), ErrorCode.INVALID_RESERVATION_STATE);
        reservation.setStatus(ReservationStatus.EXPIRED);
        assertCode(() -> service.validateForCharging(10L, 201L), ErrorCode.INVALID_RESERVATION_STATE);
        assertCode(() -> service.validateForCharging(11L, 201L), ErrorCode.FORBIDDEN);
    }

    @Test
    void rejectsPastStartAndNonIncreasingIntervalsBeforeStationLookup() {
        assertCode(() -> service.checkAvailability(10L, 101L, NOW.minusNanos(1), NOW), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.checkAvailability(10L, 101L, NOW, NOW), ErrorCode.INVALID_REQUEST);
        assertCode(() -> service.checkAvailability(10L, 101L, NOW.plusSeconds(60), NOW), ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(station, repository);
    }

    @Test
    void checksAvailabilityReasonsInContractOrder() {
        Instant end = NOW.plusSeconds(60);
        when(station.getPoint(101L)).thenReturn(new PointDto(101L, 1L, null, null,
                        PointStatus.OUT_OF_SERVICE, false, null, "TRY"))
                .thenReturn(new PointDto(101L, 1L, null, null, PointStatus.AVAILABLE, true, null, "TRY"));
        when(repository.existsByChargingPointIdAndStatus(101L, ReservationStatus.IN_USE))
                .thenReturn(true, false);
        when(repository.countActiveConfirmedOverlaps(101L, NOW, end, NOW)).thenReturn(1L);

        assertThat(service.checkAvailability(10L, 101L, NOW, end).reason())
                .isEqualTo(AvailabilityReason.POINT_UNAVAILABLE);
        verifyNoInteractions(repository);
        assertThat(service.checkAvailability(10L, 101L, NOW, end).reason())
                .isEqualTo(AvailabilityReason.POINT_IN_USE);
        verify(repository, never()).countActiveConfirmedOverlaps(101L, NOW, end, NOW);
        assertThat(service.checkAvailability(10L, 101L, NOW, end).reason())
                .isEqualTo(AvailabilityReason.RESERVATION_OVERLAP);
    }

    @Test
    void rejectsSlotThatPassesWhileStationIsBeingChecked() {
        Clock advancing = mock(Clock.class);
        when(advancing.instant()).thenReturn(NOW, NOW.plusSeconds(2));
        var reservationService = new ReservationService(repository, station, advancing,
                null, null, null, null, null);

        assertCode(() -> reservationService.checkAvailability(10L, 101L, NOW.plusSeconds(1), NOW.plusSeconds(60)),
                ErrorCode.INVALID_REQUEST);
        verify(station).getPoint(101L);
        verifyNoInteractions(repository);
    }

    @Test
    void validateDoesNotClaimTheReservationAndRejectsEarlyOrBusyStarts() {
        Reservation reservation = new Reservation();
        reservation.setId(201L);
        reservation.setUserId(10L);
        reservation.setChargingPointId(101L);
        reservation.setStatus(ReservationStatus.CONFIRMED);
        reservation.setStartTime(NOW.plusSeconds(1));
        reservation.setEndTime(NOW.plusSeconds(60));
        when(repository.findById(201L)).thenReturn(Optional.of(reservation));

        assertCode(() -> service.validateForCharging(10L, 201L), ErrorCode.OUTSIDE_RESERVATION_WINDOW);
        reservation.setStartTime(NOW);
        when(repository.existsByChargingPointIdAndStatus(101L, ReservationStatus.IN_USE)).thenReturn(true, false);
        assertCode(() -> service.validateForCharging(10L, 201L), ErrorCode.POINT_IN_USE);
        var grant = service.validateForCharging(10L, 201L);
        assertThat(grant.status()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(grant.chargingSessionId()).isNull();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        verify(repository, never()).save(any(Reservation.class));
    }

    private static void assertCode(Runnable operation, ErrorCode code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ReservationException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
