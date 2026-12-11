package it.unibo.sap.delivery.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import it.unibo.sap.delivery.application.CreateDeliveryCommand;
import it.unibo.sap.delivery.application.CreateDeliveryResult;
import it.unibo.sap.delivery.application.DeliveryExceptions.CannotCancelInFlightException;
import it.unibo.sap.delivery.application.DeliveryExceptions.DeliveryNotFoundException;
import it.unibo.sap.delivery.application.DeliveryExceptions.ForbiddenDeliveryAccessException;
import it.unibo.sap.delivery.application.DeliveryExceptions.ValidationRejectedException;
import it.unibo.sap.delivery.application.DeliveryService;
import it.unibo.sap.delivery.application.TrackingHandle;
import it.unibo.sap.delivery.application.fleet.FleetViews;
import it.unibo.sap.delivery.domain.deliveries.DeliverySchedulingView;
import it.unibo.sap.delivery.domain.deliveries.DeliveryStatus;
import it.unibo.sap.delivery.domain.deliveries.DeliveryTrackingView;
import it.unibo.sap.delivery.kafka.OutputEventChannel;
import it.unibo.sap.delivery.support.FakeSessionValidator;
import it.unibo.sap.delivery.support.KafkaTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Kafka contract of the {@link DeliveryServiceController} for every command: the reply on the approved or
 * rejected channel and the errorType of each failure, with the application service stubbed.
 */
@Tag("integration")
class DeliveryServiceControllerIntegrationTest {

    private static final long TIMEOUT_S = 20;
    private static final String SENDER = "user-1";
    private static final String OK = "DLV-OK";
    private static final String MISSING = "DLV-MISSING";
    private static final Map<String, Supplier<RuntimeException>> FAILURES = Map.of(
            MISSING, DeliveryNotFoundException::new,
            "DLV-FLIGHT", CannotCancelInFlightException::new,
            "DLV-FOREIGN", ForbiddenDeliveryAccessException::new,
            "DLV-CONFLICT", () -> new IllegalStateException("Delivery already cancelled"),
            "DLV-BOOM", () -> new UnsupportedOperationException("boom"));

    private static final Map<String, CompletableFuture<JsonObject>> REPLIES = new ConcurrentHashMap<>();
    private static final Map<String, OutputEventChannel> COMMANDS = new ConcurrentHashMap<>();
    private static final AtomicReference<CreateDeliveryCommand> LAST_CREATE = new AtomicReference<>();
    private static Vertx vertx;

    @BeforeAll
    static void startService() throws Exception {
        vertx = Vertx.vertx();
        final Set<String> topics = new HashSet<>(Set.of(
                "create-delivery-requests-approved", "create-delivery-requests-rejected",
                "delivery-tracking-" + OK + "-external-events"));
        final Set<String> ids = new HashSet<>(FAILURES.keySet());
        ids.add(OK);
        for (final String id : ids) {
            for (final String outcome : List.of("approved", "rejected")) {
                topics.add("get-delivery-" + id + "-detail-requests-" + outcome);
                topics.add("cancel-delivery-" + id + "-requests-" + outcome);
                topics.add("delivery-" + id + "-tracking-requests-" + outcome);
                topics.add("stop-tracking-" + id + "-requests-" + outcome);
            }
        }
        // replies carry the requestId; the frames forwarded to the tracking channel do not
        KafkaTestSupport.consumer(vertx, topics, ev -> reply(ev.containsKey("requestId")
                ? ev.getString("requestId")
                : ev.getString("event") + ":" + ev.getString("deliveryId")).complete(ev));

        final var controller = new DeliveryServiceController(new StubDeliveryService(),
                new RequestAuthorizer(new FakeSessionValidator()), 0, KafkaTestSupport.brokerAddress());
        vertx.deployVerticle(controller).toCompletionStage().toCompletableFuture().get(TIMEOUT_S, TimeUnit.SECONDS);
    }

    @AfterAll
    static void stopService() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(TIMEOUT_S, TimeUnit.SECONDS);
    }

    @Test
    void anImmediateDeliveryIsApprovedWithItsDrone() throws Exception {
        final JsonObject reply = create(new JsonObject());

        assertNull(reply.getString("errorType"));
        assertEquals("DLV-NEW", reply.getString("deliveryId"));
        assertEquals("DRN-1", reply.getString("assignedDroneId"));
    }

    @ParameterizedTest
    @CsvSource({"2026-12-24T10:00:00+01:00", "2026-12-24T10:00:00"})
    void aScheduledDeliveryAcceptsAnOffsetOrALocalDateTime(final String scheduledAt) throws Exception {
        final JsonObject reply = create(new JsonObject().put("immediate", false).put("scheduledAt", scheduledAt));

        assertEquals("SCHEDULED", reply.getString("status"));
        assertFalse(reply.containsKey("assignedDroneId"));
        assertEquals(LocalDateTime.of(2026, 12, 24, 10, 0), LAST_CREATE.get().scheduledAt());
    }

    static Stream<Arguments> rejectedCreations() {
        return Stream.of(
                Arguments.of(new JsonObject().putNull("destinationPlace"), "BAD_REQUEST"),
                Arguments.of(new JsonObject().put("deadlineMinutes", 0), "BAD_REQUEST"),
                Arguments.of(new JsonObject().put("immediate", false).put("scheduledAt", "tomorrow"), "BAD_REQUEST"),
                Arguments.of(new JsonObject().put("weight", -1.0), "BAD_REQUEST"),
                Arguments.of(new JsonObject().put("weight", 12.0), "VALIDATION_REJECTED"),
                Arguments.of(new JsonObject().put("weight", 7.0), "INTERNAL"));
    }

    @ParameterizedTest
    @MethodSource("rejectedCreations")
    void aRejectedCreationCarriesItsErrorType(final JsonObject overrides, final String errorType) throws Exception {
        final JsonObject reply = create(overrides);

        assertEquals(errorType, reply.getString("errorType"));
        assertNull(reply.getString("deliveryId"));
    }

    @Test
    void theDetailOfADeliveryIsApprovedWithTheFormattedEstimate() throws Exception {
        final JsonObject reply = command("get-delivery-detail-requests", OK, SENDER);

        assertNull(reply.getString("errorType"));
        assertEquals("IN_PROGRESS", reply.getString("status"));
        assertEquals("00:02:05", reply.getString("estimatedTimeRemainingFormatted"));
    }

    @ParameterizedTest
    @CsvSource({"DLV-MISSING, NOT_FOUND", "DLV-BOOM, INTERNAL"})
    void aFailedDetailCarriesItsErrorType(final String deliveryId, final String errorType) throws Exception {
        assertEquals(errorType, command("get-delivery-detail-requests", deliveryId, SENDER).getString("errorType"));
    }

    @ParameterizedTest
    @CsvSource({
        "DLV-OK, CANCELLED, ",
        "DLV-MISSING, , NOT_FOUND",
        "DLV-FLIGHT, , CANNOT_CANCEL_IN_FLIGHT",
        "DLV-FOREIGN, , FORBIDDEN",
        "DLV-CONFLICT, , CONFLICT",
        "DLV-BOOM, , INTERNAL"})
    void aCancellationRepliesWithItsOutcome(final String deliveryId, final String status, final String errorType)
            throws Exception {
        final JsonObject reply = command("cancel-delivery-requests", deliveryId, SENDER);

        assertEquals(status, reply.getString("status"));
        assertEquals(errorType, reply.getString("errorType"));
    }

    @Test
    void trackingStartsAndStopsOnlyOnce() throws Exception {
        assertEquals("TRK-" + OK, command("delivery-tracking-requests", OK, SENDER).getString("trackingSessionId"));

        assertEquals("STOPPED", command("stop-tracking-requests", OK, SENDER).getString("status"));
        assertEquals("TRACKING_CLOSED",
                reply("TRACKING_CLOSED:" + OK).get(TIMEOUT_S, TimeUnit.SECONDS).getString("event"));
        assertEquals("NOT_FOUND", command("stop-tracking-requests", OK, SENDER).getString("errorType"));
    }

    @Test
    void trackingAnUnknownDeliveryIsRejectedAsNotFound() throws Exception {
        assertEquals("NOT_FOUND", command("delivery-tracking-requests", MISSING, SENDER).getString("errorType"));
    }

    @ParameterizedTest
    @CsvSource({
        "get-delivery-detail-requests, invalid-session, UNAUTHORIZED",
        "cancel-delivery-requests, invalid-session, UNAUTHORIZED",
        "delivery-tracking-requests, invalid-session, UNAUTHORIZED",
        "stop-tracking-requests, invalid-session, UNAUTHORIZED",
        "get-delivery-detail-requests, admin-1, FORBIDDEN",
        "cancel-delivery-requests, admin-1, FORBIDDEN",
        "delivery-tracking-requests, admin-1, FORBIDDEN",
        "stop-tracking-requests, admin-1, FORBIDDEN"})
    void everyCommandRequiresASenderSession(final String channel, final String sessionId, final String errorType)
            throws Exception {
        assertEquals(errorType, command(channel, OK, sessionId).getString("errorType"));
    }

    private static CompletableFuture<JsonObject> reply(final String key) {
        return REPLIES.computeIfAbsent(key, k -> new CompletableFuture<>());
    }

    private static JsonObject send(final String channel, final String sessionId, final JsonObject payload)
            throws Exception {
        final String requestId = UUID.randomUUID().toString();
        COMMANDS.computeIfAbsent(channel, c -> new OutputEventChannel(vertx, c, KafkaTestSupport.brokerAddress()))
                .postEvent(payload.put("requestId", requestId).put("sessionId", sessionId));
        return reply(requestId).get(TIMEOUT_S, TimeUnit.SECONDS);
    }

    private static JsonObject command(final String channel, final String deliveryId, final String sessionId)
            throws Exception {
        return send(channel, sessionId, new JsonObject().put("deliveryId", deliveryId));
    }

    private static JsonObject create(final JsonObject overrides) throws Exception {
        return send("create-delivery-requests", SENDER, new JsonObject()
                .put("weight", 2.0)
                .put("startingPlace", new JsonObject().put("street", "via Emilia").put("number", 9))
                .put("destinationPlace", new JsonObject().put("street", "via Veneto").put("number", 5))
                .put("deadlineMinutes", 60)
                .mergeIn(overrides));
    }

    private static final class StubDeliveryService implements DeliveryService {

        @Override
        public CreateDeliveryResult createDelivery(final CreateDeliveryCommand command) {
            LAST_CREATE.set(command);
            if (command.weightKg() > 10) {
                throw new ValidationRejectedException("No drone can carry this package");
            }
            if (command.weightKg() < 0) {
                throw new IllegalArgumentException("Weight must be positive");
            }
            if (command.weightKg() == 7) {
                throw new IllegalStateException("Unexpected failure");
            }
            return command.immediate()
                    ? new CreateDeliveryResult("DLV-NEW", "IN_PROGRESS", "DRN-1")
                    : new CreateDeliveryResult("DLV-NEW", "SCHEDULED", null);
        }

        @Override
        public void cancelDelivery(final String deliveryId, final String senderId) {
            failFor(deliveryId);
        }

        @Override
        public Optional<DeliveryTrackingView> getDelivery(final String deliveryId, final String senderId) {
            if (MISSING.equals(deliveryId)) {
                return Optional.empty();
            }
            failFor(deliveryId);
            return Optional.of(new DeliveryTrackingView(deliveryId, DeliveryStatus.IN_PROGRESS, 125));
        }

        @Override
        public TrackingHandle startTracking(final String deliveryId, final String senderId) {
            failFor(deliveryId);
            return new TrackingHandle("TRK-" + deliveryId, deliveryId);
        }

        @Override
        public void assignDueScheduledDeliveries(final LocalDateTime now) {
            // the scheduler is not part of the Kafka contract
        }

        @Override
        public List<FleetViews.FleetDroneView> viewFleet() {
            return List.of();
        }

        @Override
        public List<DeliverySchedulingView> viewScheduling(final String droneIdFilter) {
            return List.of();
        }

        private static void failFor(final String deliveryId) {
            final Supplier<RuntimeException> failure = FAILURES.get(deliveryId);
            if (failure != null) {
                throw failure.get();
            }
        }
    }
}
