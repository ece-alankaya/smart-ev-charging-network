package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.api.dto.CreateReservationRequest;
import edu.comp301.ev.reservation.api.dto.StartOutcome;
import edu.comp301.ev.reservation.persistence.ReservationRepository;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.client.StationClient;
import edu.comp301.ev.reservation.client.dto.ConnectorType;
import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.client.dto.PointStatus;
import edu.comp301.ev.reservation.domain.ReservationStatus;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "reservation.security.require-credentials=false")
class ReservationApplicationIntegrationTest {

    @Autowired
    private ReservationService reservations;

    @Autowired
    private ReservationRepository repository;

    @MockitoBean
    private StationClient station;

    @Test
    void replaysOriginalResponseAfterCancellation() {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        var request = new CreateReservationRequest(pointId, start, start.plusSeconds(900));
        UUID key = UUID.randomUUID();

        var original = reservations.createReservation(1L, key, request);
        assertThat(reservations.cancel(1L, original.id()).status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(reservations.createReservation(1L, key, request)).isEqualTo(original);
        assertThatThrownBy(() -> reservations.createReservation(1L, key,
                new CreateReservationRequest(pointId, start, start.plusSeconds(901))))
                .isInstanceOfSatisfying(ReservationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        verify(station, times(1)).getPoint(pointId);
    }

    @Test
    void serializesOverlappingCreatesAndAcceptsAdjacentSlot() throws Exception {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        Instant end = start.plusSeconds(900);
        var request = new CreateReservationRequest(pointId, start, end);
        CountDownLatch ready = new CountDownLatch(2);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> createConcurrently(1L, request, ready));
            var second = pool.submit(() -> createConcurrently(2L, request, ready));
            assertThat(new int[]{first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(201, 409);
        }

        assertThat(reservations.createReservation(3L, UUID.randomUUID(),
                new CreateReservationRequest(pointId, end, end.plusSeconds(900))).status())
                .isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void startAndResolutionKeepTheirFirstOutcome() {
        long pointId = availablePoint();
        Instant future = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        Long id = reservations.createReservation(1L, UUID.randomUUID(),
                new CreateReservationRequest(pointId, future, future.plusSeconds(900))).id();
        var fixture = repository.findById(id).orElseThrow();
        fixture.setStartTime(future.minusSeconds(1200));
        repository.saveAndFlush(fixture);

        assertThat(reservations.resolveStart(id, 10L).outcome()).isEqualTo(StartOutcome.ABORTED);
        assertThatThrownBy(() -> reservations.startCharging(1L, id, 10L))
                .isInstanceOfSatisfying(ReservationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.START_ABORTED));

        var grant = reservations.startCharging(1L, id, 11L);
        assertThat(reservations.resolveStart(id, 11L).grant()).isEqualTo(grant);
        assertThat(reservations.startCharging(1L, id, 11L)).isEqualTo(grant);
        assertThatThrownBy(() -> reservations.cancel(1L, id))
                .isInstanceOfSatisfying(ReservationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_RESERVATION_STATE));

        var completed = reservations.completeCharging(id, 11L);
        assertThat(completed.status()).isEqualTo(ReservationStatus.COMPLETED);
        assertThat(reservations.completeCharging(id, 11L)).isEqualTo(completed);
    }

    @Test
    void expirationPersistsStatusInBoundedBatches() {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(60).truncatedTo(ChronoUnit.SECONDS);
        Instant end = start.plusSeconds(60);
        var created = reservations.createReservation(1L, UUID.randomUUID(),
                new CreateReservationRequest(pointId, start, end));

        assertThat(reservations.expireDueReservations(end, 1)).isEqualTo(1);
        assertThat(reservations.expireDueReservations(end, 1)).isZero();
        assertThat(repository.findById(created.id()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
    }

    @Test
    void replaysDeterministicOverlapAfterTheSlotIsReleased() {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        var request = new CreateReservationRequest(pointId, start, start.plusSeconds(300));
        var occupying = reservations.createReservation(1L, UUID.randomUUID(), request);
        UUID rejectedKey = UUID.randomUUID();

        assertConflict(() -> reservations.createReservation(2L, rejectedKey, request), ErrorCode.RESERVATION_OVERLAP);
        reservations.cancel(1L, occupying.id());
        assertConflict(() -> reservations.createReservation(2L, rejectedKey, request), ErrorCode.RESERVATION_OVERLAP);
        verify(station, times(2)).getPoint(pointId);
        assertThat(reservations.createReservation(2L, UUID.randomUUID(), request).status())
                .isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void concurrentRequestsWithSameKeyReturnSameReservation() throws Exception {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        var request = new CreateReservationRequest(pointId, start, start.plusSeconds(300));
        UUID key = UUID.randomUUID();
        CountDownLatch ready = new CountDownLatch(2);

        java.util.concurrent.Callable<edu.comp301.ev.reservation.api.dto.ReservationDto> operation = () -> {
            ready.countDown();
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent calls did not start.");
            }
            return reservations.createReservation(77L, key, request);
        };

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(operation);
            var second = pool.submit(operation);
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(reservations.listMine(77L).stream().filter(dto -> dto.chargingPointId().equals(pointId))).hasSize(1);
    }

    @Test
    void temporaryStationFailureDoesNotConsumeKey() {
        long pointId = availablePoint();
        Instant start = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        var request = new CreateReservationRequest(pointId, start, start.plusSeconds(300));
        var point = station.getPoint(pointId);
        when(station.getPoint(pointId))
                .thenThrow(new ReservationException(ErrorCode.DEPENDENCY_UNAVAILABLE, "Station unavailable."))
                .thenReturn(point);
        UUID key = UUID.randomUUID();
        assertConflict(() -> reservations.createReservation(1L, key, request), ErrorCode.DEPENDENCY_UNAVAILABLE);
        assertThat(reservations.createReservation(1L, key, request).status()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void startAndCancelAllowOnlyOneTransition() throws Exception {
        Long id = createActiveWindow();
        CountDownLatch ready = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = pool.submit(() -> transitionAtBarrier(ready, () -> reservations.startCharging(1L, id, 31L)));
            var cancel = pool.submit(() -> transitionAtBarrier(ready, () -> reservations.cancel(1L, id)));
            assertThat(new boolean[]{start.get(15, TimeUnit.SECONDS), cancel.get(15, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(reservations.getMine(1L, id).status())
                .isIn(ReservationStatus.CANCELLED, ReservationStatus.IN_USE);
    }

    @Test
    void concurrentStartAndResolutionAgreeOnTheOutcome() throws Exception {
        Long id = createActiveWindow();
        CountDownLatch ready = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = pool.submit(() -> {
                awaitTogether(ready);
                try {
                    reservations.startCharging(1L, id, 32L);
                    return StartOutcome.CLAIMED;
                } catch (ReservationException ex) {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.START_ABORTED);
                    return StartOutcome.ABORTED;
                }
            });
            var resolution = pool.submit(() -> {
                awaitTogether(ready);
                return reservations.resolveStart(id, 32L).outcome();
            });
            assertThat(start.get(15, TimeUnit.SECONDS)).isEqualTo(resolution.get(15, TimeUnit.SECONDS));
        }
    }

    private Long createActiveWindow() {
        long pointId = availablePoint();
        Instant future = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
        Long id = reservations.createReservation(1L, UUID.randomUUID(),
                new CreateReservationRequest(pointId, future, future.plusSeconds(900))).id();
        var fixture = repository.findById(id).orElseThrow();
        fixture.setStartTime(future.minusSeconds(1200));
        repository.saveAndFlush(fixture);
        return id;
    }

    private static boolean transitionAtBarrier(CountDownLatch ready, Runnable operation) throws InterruptedException {
        awaitTogether(ready);
        try {
            operation.run();
            return true;
        } catch (ReservationException ex) {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_RESERVATION_STATE);
            return false;
        }
    }

    private static void awaitTogether(CountDownLatch ready) throws InterruptedException {
        ready.countDown();
        if (!ready.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent calls did not start.");
        }
    }

    private static void assertConflict(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ReservationException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private int createConcurrently(long user, CreateReservationRequest request, CountDownLatch ready)
            throws InterruptedException {
        ready.countDown();
        if (!ready.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent requests did not start.");
        }
        try {
            reservations.createReservation(user, UUID.randomUUID(), request);
            return 201;
        } catch (ReservationException ex) {
            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESERVATION_OVERLAP);
            return 409;
        }
    }

    private long availablePoint() {
        long id = ThreadLocalRandom.current().nextLong(100_000, Long.MAX_VALUE);
        when(station.getPoint(id)).thenReturn(new PointDto(id, 1L, ConnectorType.TYPE_2,
                new BigDecimal("22.00"), PointStatus.AVAILABLE, true, new BigDecimal("7.5000"), "TRY"));
        return id;
    }
}