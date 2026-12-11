package it.unibo.sap.gateway.infrastructure;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import it.unibo.sap.gateway.application.AccountService;
import it.unibo.sap.gateway.kafka.InputEventChannel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Routes of the {@link APIGatewayController} with the downstream proxies stubbed: the status and body of each
 * endpoint, the mapping of downstream failures and the tracking relay.
 */
class APIGatewayControllerTest {

    private static final String HOST = "localhost";
    private static final String SESSIONS = "/api/v1/user-sessions/";
    private static final String BOOM = "boom";
    private static final String DOWNSTREAM_FAILURE = "downstream failure";
    private static final String TRACKING_SESSION = "TRK-1";

    private static Vertx vertx;
    private static WebClient client;
    // kept referenced: Vert.x 5 closes the connections of a client collected by the GC
    private static WebSocketClient wsClient;
    private static int port;

    @BeforeAll
    static void startGateway() throws Exception {
        vertx = Vertx.vertx();
        final var controller = new APIGatewayController(new StubAccountService(), new StubDeliveryProxy(),
                new StubSessionProxy(), HOST, 0);
        vertx.deployVerticle(controller).toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
        port = controller.port();
        client = WebClient.create(vertx);
        wsClient = vertx.createWebSocketClient();
    }

    @AfterAll
    static void stopGateway() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
    }

    @Test
    void aLoginAnswersWithTheStatusOfTheSessionService() throws Exception {
        final HttpResponse<Buffer> response = send(HttpMethod.POST, "/api/v1/login", credentials("marco"));

        assertEquals(200, response.statusCode());
        assertEquals("sess-marco", response.bodyAsJsonObject().getString("sessionId"));
        assertFalse(response.bodyAsJsonObject().containsKey("_statusCode"));
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/login", "/api/v1/accounts"})
    void credentialsWithoutPasswordAreRejected(final String path) throws Exception {
        assertEquals(400, send(HttpMethod.POST, path, new JsonObject().put("username", "marco")).statusCode());
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/login", "/api/v1/accounts"})
    void aFailingDownstreamServiceIsABadGateway(final String path) throws Exception {
        final HttpResponse<Buffer> response = send(HttpMethod.POST, path, credentials(BOOM));

        assertEquals(502, response.statusCode());
        assertEquals(DOWNSTREAM_FAILURE, response.bodyAsJsonObject().getString("error"));
    }

    @Test
    void aCreatedDeliveryAnswersWithTheStatusOfTheDeliveryService() throws Exception {
        final HttpResponse<Buffer> response =
                send(HttpMethod.POST, SESSIONS + "sender/create-delivery", new JsonObject().put("weight", 2));

        assertEquals(201, response.statusCode());
        assertEquals("DLV-1", response.bodyAsJsonObject().getString("deliveryId"));
        assertFalse(response.bodyAsJsonObject().containsKey("_statusCode"));
    }

    @ParameterizedTest
    @CsvSource({"forbidden, 403", "crash, 404"})
    void aFailingDeliveryCallIsMappedToAnError(final String sessionId, final int status) throws Exception {
        assertEquals(status,
                send(HttpMethod.POST, SESSIONS + sessionId + "/create-delivery", new JsonObject()).statusCode());
    }

    @ParameterizedTest
    @CsvSource({"DLV-1, 200", "DLV-FLIGHT, 409"})
    void aCancellationAnswersWithTheStatusOfTheDeliveryService(final String deliveryId, final int status)
            throws Exception {
        assertEquals(status, send(HttpMethod.POST, SESSIONS + "sender/cancel-delivery",
                new JsonObject().put("deliveryId", deliveryId)).statusCode());
    }

    @Test
    void trackingAnswersWithTheWebSocketUrlOfTheGateway() throws Exception {
        final HttpResponse<Buffer> response = track("DLV-1");

        assertEquals(200, response.statusCode());
        assertEquals("ws://localhost:" + port + "/api/v1/track/" + TRACKING_SESSION + "?sessionId=sender",
                response.bodyAsJsonObject().getString("webSocketUrl"));
    }

    @ParameterizedTest
    @CsvSource({"DLV-MISSING, 404", "DLV-UNTRACKED, 200"})
    void trackingWithoutATrackingSessionHasNoWebSocketUrl(final String deliveryId, final int status)
            throws Exception {
        final HttpResponse<Buffer> response = track(deliveryId);

        assertEquals(status, response.statusCode());
        assertFalse(response.bodyAsJsonObject().containsKey("webSocketUrl"));
    }

    @ParameterizedTest
    @CsvSource({"DLV-1, 200", "DLV-OTHER, 404"})
    void theDetailOfADeliveryIsFoundOrNot(final String deliveryId, final int status) throws Exception {
        assertEquals(status, send(HttpMethod.GET, SESSIONS + "sender/deliveries/" + deliveryId, null).statusCode());
    }

    @ParameterizedTest
    @CsvSource({"admin-1, 200", "sender, 403"})
    void theFleetIsShownOnlyToAnAdmin(final String sessionId, final int status) throws Exception {
        assertEquals(status, send(HttpMethod.GET, SESSIONS + sessionId + "/admin/fleet", null).statusCode());
    }

    @Test
    void theSchedulingForwardsTheDroneFilter() throws Exception {
        final JsonArray scheduling =
                send(HttpMethod.GET, SESSIONS + "admin-1/admin/scheduling?droneId=DRN-2", null).bodyAsJsonArray();

        assertEquals("DRN-2", scheduling.getJsonObject(0).getString("droneId"));
    }

    @Test
    void aTrackingHandshakeWithoutTheSessionIsRejected() {
        assertThrows(ExecutionException.class, () -> connect("/api/v1/track/" + TRACKING_SESSION + "?other=x"));
    }

    @Test
    void theRelayForwardsFramesUntilTrackingIsClosed() throws Exception {
        final List<String> frames = new CopyOnWriteArrayList<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        final WebSocket socket = connect("/api/v1/track/" + TRACKING_SESSION + "?sessionId=sender");
        socket.textMessageHandler(frames::add);
        socket.closeHandler(v -> closed.complete(null));
        socket.writeTextMessage("{}");

        // the relay opens on the first client frame: publish until it forwards one
        final long timer = vertx.setPeriodic(100, id ->
                vertx.eventBus().publish(TRACKING_SESSION, new JsonObject().put("status", "IN_PROGRESS")));
        for (int i = 0; i < 100 && frames.isEmpty(); i++) {
            Thread.sleep(100);
        }
        vertx.cancelTimer(timer);
        vertx.eventBus().publish(TRACKING_SESSION, new JsonObject().put("event", "TRACKING_CLOSED"));

        closed.get(15, TimeUnit.SECONDS);
        assertTrue(frames.stream().anyMatch(frame -> frame.contains("IN_PROGRESS")));
        assertTrue(frames.stream().anyMatch(frame -> frame.contains("TRACKING_CLOSED")));
    }

    @Test
    void theRelayOfAnUnknownTrackingSessionAnswersWithAnError() throws Exception {
        final CompletableFuture<String> error = new CompletableFuture<>();
        final WebSocket socket = connect("/api/v1/track/TRK-UNKNOWN?sessionId=sender");
        socket.textMessageHandler(error::complete);
        socket.writeTextMessage("{}");

        assertEquals("Unknown tracking session", new JsonObject(error.get(15, TimeUnit.SECONDS)).getString("error"));
    }

    private static JsonObject credentials(final String username) {
        return new JsonObject().put("username", username).put("password", "Secret#123");
    }

    private static HttpResponse<Buffer> track(final String deliveryId) throws Exception {
        return send(HttpMethod.POST, SESSIONS + "sender/track-delivery",
                new JsonObject().put("deliveryId", deliveryId));
    }

    private static HttpResponse<Buffer> send(final HttpMethod method, final String path, final JsonObject body)
            throws Exception {
        final var request = client.request(method, port, HOST, path);
        return (body == null ? request.send() : request.sendJsonObject(body))
                .toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }

    private static WebSocket connect(final String uri) throws Exception {
        return wsClient.connect(port, HOST, uri)
                .toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }

    private static final class StubAccountService implements AccountService {

        @Override
        public JsonObject register(final String username, final String password) {
            if (BOOM.equals(username)) {
                throw new IllegalStateException(DOWNSTREAM_FAILURE);
            }
            return new JsonObject().put("accountId", "acc-" + username).put("_statusCode", 201);
        }

        @Override
        public Future<Boolean> pingHealth() {
            return Future.succeededFuture(true);
        }
    }

    private static final class StubSessionProxy extends SessionServiceProxy {

        StubSessionProxy() {
            super(null, HOST, 0);
        }

        @Override
        public Future<Boolean> pingHealth() {
            return Future.succeededFuture(true);
        }

        @Override
        public JsonObject login(final String username, final String password) {
            if (BOOM.equals(username)) {
                throw new IllegalStateException(DOWNSTREAM_FAILURE);
            }
            return new JsonObject().put("sessionId", "sess-" + username).put("_statusCode", 200);
        }

        @Override
        public Optional<ValidatedCaller> introspect(final String sessionId) {
            return Optional.of(new ValidatedCaller("acc-" + sessionId, "SENDER"));
        }
    }

    private static final class StubDeliveryProxy extends DeliveryServiceProxy {

        StubDeliveryProxy() {
            super(vertx, null, null, HOST, 0, 0, "localhost:1");
        }

        @Override
        public Future<Boolean> pingHealth() {
            return Future.succeededFuture(true);
        }

        @Override
        public JsonObject createDelivery(final JsonObject request, final String sessionId) {
            if ("forbidden".equals(sessionId)) {
                throw new SecurityException("Forbidden");
            }
            if ("crash".equals(sessionId)) {
                throw new IllegalStateException("delivery-service did not respond");
            }
            return new JsonObject().put("deliveryId", "DLV-1").put("_statusCode", 201);
        }

        @Override
        public JsonObject cancelDelivery(final String deliveryId, final String sessionId) {
            return "DLV-FLIGHT".equals(deliveryId)
                    ? new JsonObject().put("error", "Cannot cancel in flight").put("_statusCode", 409)
                    : new JsonObject().put("status", "CANCELLED").put("_statusCode", 200);
        }

        @Override
        public Optional<JsonObject> getDelivery(final String deliveryId, final String sessionId) {
            return "DLV-1".equals(deliveryId) ? Optional.of(new JsonObject().put("deliveryId", deliveryId))
                    : Optional.empty();
        }

        @Override
        public JsonObject trackDelivery(final String deliveryId, final String sessionId) {
            return switch (deliveryId) {
                case "DLV-1" -> new JsonObject().put("trackingSessionId", TRACKING_SESSION).put("_statusCode", 201);
                case "DLV-MISSING" -> new JsonObject().put("error", "Delivery not found").put("_statusCode", 404);
                default -> new JsonObject().put("_statusCode", 201);
            };
        }

        @Override
        public JsonObject viewFleet(final String sessionId) {
            return "admin-1".equals(sessionId)
                    ? new JsonObject().put("fleet", new JsonArray().add(new JsonObject().put("droneId", "DRN-1")))
                    : new JsonObject().put("_statusCode", 403).put("error", "Forbidden: requires ADMIN role");
        }

        @Override
        public JsonObject viewScheduling(final String droneId, final String sessionId) {
            return new JsonObject().put("scheduling", new JsonArray().add(new JsonObject().put("droneId", droneId)));
        }

        @Override
        public Optional<String> ownerFor(final String trackingSessionId) {
            return Optional.of("acc-sender");
        }

        @Override
        public Optional<String> deliveryIdFor(final String trackingSessionId) {
            return TRACKING_SESSION.equals(trackingSessionId) ? Optional.of("DLV-1") : Optional.empty();
        }

        @Override
        public InputEventChannel createAnEventChannel(final String deliveryId, final String trackingSessionId) {
            // never subscribed: the test publishes the frames on the event bus itself
            return new InputEventChannel(vertx, "unused", "localhost:1");
        }
    }
}
