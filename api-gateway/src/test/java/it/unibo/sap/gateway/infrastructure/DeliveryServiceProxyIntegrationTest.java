package it.unibo.sap.gateway.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.handler.BodyHandler;
import it.unibo.sap.gateway.support.FakeDeliveryKafka;
import it.unibo.sap.gateway.support.KafkaTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration test (Kafka) del {@link DeliveryServiceProxy} contro un finto delivery-service lato Kafka
 * ({@link FakeDeliveryKafka}): verifica che il proxy traduca create/get/cancel in request/reply sui
 * canali Kafka e mappi le risposte approved/rejected (errorType -> statusCode). L'admin (viewFleet)
 * resta HTTP verso uno stub. Richiede un broker reale.
 */
@Tag("integration")
class DeliveryServiceProxyIntegrationTest {

    private static int adminStubPort;
    private static final String HOST = "localhost";

    private static Vertx vertx;
    private static WebClient webClient;
    private static DeliveryServiceProxy proxy;
    private static final java.util.concurrent.atomic.AtomicReference<String> LAST_FLEET_SESSION_HEADER =
            new java.util.concurrent.atomic.AtomicReference<>();

    @BeforeAll
    static void startStub() {
        vertx = Vertx.vertx();

        new FakeDeliveryKafka(vertx);

        final Router router = Router.router(vertx);
        router.route("/api/v1/*").handler(BodyHandler.create());
        router.get("/api/v1/admin/fleet").handler(ctx -> {
            final String sessionId = ctx.request().getHeader("X-Session-Id");
            LAST_FLEET_SESSION_HEADER.set(sessionId);
            if ("sender".equals(sessionId)) {
                ctx.response().setStatusCode(403)
                        .end(new JsonObject().put("error", "Forbidden: requires ADMIN role").encode());
            } else if ("broken".equals(sessionId)) {
                ctx.response().setStatusCode(500).end("Internal Server Error");
            } else {
                ctx.response().setStatusCode(200).putHeader("Content-Type", "application/json")
                        .end(new JsonArray().add(new JsonObject()
                                .put("droneId", "DRN-1").put("status", "AVAILABLE")).encode());
            }
        });
        router.get("/api/v1/admin/scheduling").handler(ctx -> ctx.json(new JsonArray()
                .add(new JsonObject().put("droneId", ctx.queryParams().get("droneId")))));
        router.get("/api/v1/health").handler(ctx -> ctx.json(new JsonObject().put("status", "UP")));
        router.get("/api/v1/user-sessions/:sessionId").handler(ctx ->
                ctx.response().setStatusCode(200).putHeader("Content-Type", "application/json")
                        .end(new JsonObject()
                                .put("accountId", "acc-" + ctx.pathParam("sessionId"))
                                .put("role", "SENDER").encode()));
        adminStubPort = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().join().actualPort();

        webClient = WebClient.create(vertx);
        final SessionServiceProxy sessionProxy = new SessionServiceProxy(webClient, HOST, adminStubPort);
        proxy = new DeliveryServiceProxy(
                vertx, webClient, sessionProxy, HOST, adminStubPort, adminStubPort,
                KafkaTestSupport.brokerAddress());

       try {
            Thread.sleep(5000);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @AfterAll
    static void stopStub() {
        if (vertx != null) {
            final CountDownLatch latch = new CountDownLatch(1);
            vertx.close().onComplete(ar -> latch.countDown());
            await(latch);
        }
    }

    @Test
    void createDeliveryForwardsBodyAndReturnsStatusAndPayload() {
        final JsonObject result = proxy.createDelivery(new JsonObject().put("weight", 2.0), "user-1");

        assertEquals(201, result.getInteger("_statusCode"));
        assertEquals("DLV-1", result.getString("deliveryId"));
        assertEquals("DRN-1", result.getString("assignedDroneId"));
        assertEquals(2.0, result.getDouble("echoWeight"), 1e-9);
    }

    @Test
    void createDeliveryMapsAValidationRejectionTo422() {
        final JsonObject result = proxy.createDelivery(new JsonObject().put("weight", 12.0), "user-1");

        assertEquals(422, result.getInteger("_statusCode"));
        assertEquals("No drone can carry this package", result.getString("error"));
    }

    @Test
    void getDeliveryReturnsThePayloadForTheOwner() {
        final Optional<JsonObject> result = proxy.getDelivery("DLV-1", "user-1");
        assertTrue(result.isPresent());
        assertEquals("IN_PROGRESS", result.get().getString("status"));
    }

    @Test
    void getDeliveryReturnsEmptyWhenDownstreamRejectsNotFound() {
        final Optional<JsonObject> result = proxy.getDelivery("DLV-1", "intruder");
        assertFalse(result.isPresent());
    }

    @Test
    void cancelDeliveryReturnsCancelledStatus() {
        final JsonObject result = proxy.cancelDelivery("DLV-1", "user-1");
        assertEquals("CANCELLED", result.getString("status"));
    }

    @Test
    void viewFleetWrapsTheDownstreamArray() {
        final JsonObject result = proxy.viewFleet("user-1");
        final JsonArray fleet = result.getJsonArray("fleet");
        assertEquals(1, fleet.size());
        assertEquals("DRN-1", fleet.getJsonObject(0).getString("droneId"));
    }

    @Test
    void viewFleetPropagatesTheSessionIdAsHeaderToTheAdminEndpoint() {
        proxy.viewFleet("sess-42");
        assertEquals("sess-42", LAST_FLEET_SESSION_HEADER.get(),
                "the gateway must propagate the identity as X-Session-Id on the admin views");
    }

    @Test
    void trackDeliveryCapturesTheOwnerAccountFromIntrospection() {
        proxy.trackDelivery("DLV-9", "sess-owner");
        assertEquals(Optional.of("acc-sess-owner"),
                proxy.ownerFor(FakeDeliveryKafka.trackingSessionFor("DLV-9")),
                "the owner captured for a tracking session must be the introspected accountId of the tracker");
    }

    @ParameterizedTest
    @CsvSource({"BAD_REQUEST, 400", "UNAUTHORIZED, 401", "FORBIDDEN, 403", "INTERNAL, 500"})
    void createDeliveryMapsEachErrorTypeToAStatus(final String errorType, final int status) {
        assertEquals(status, proxy.createDelivery(new JsonObject().put("weight", 2.0), "err-" + errorType)
                .getInteger("_statusCode"));
    }

    @ParameterizedTest
    @CsvSource({"CANNOT_CANCEL_IN_FLIGHT, 409", "CONFLICT, 409", "NOT_FOUND, 404", "UNAUTHORIZED, 401",
        "FORBIDDEN, 403", "INTERNAL, 500"})
    void cancelDeliveryMapsEachErrorTypeToAStatus(final String errorType, final int status) {
        final JsonObject result = proxy.cancelDelivery("DLV-1", "err-" + errorType);

        assertEquals(status, result.getInteger("_statusCode"));
        assertEquals("Forced failure", result.getString("error"));
    }

    @ParameterizedTest
    @CsvSource({"NOT_FOUND, 404", "UNAUTHORIZED, 401", "FORBIDDEN, 403", "INTERNAL, 500"})
    void trackDeliveryMapsEachErrorTypeToAStatus(final String errorType, final int status) {
        assertEquals(status, proxy.trackDelivery("DLV-1", "err-" + errorType).getInteger("_statusCode"));
    }

    @ParameterizedTest
    @CsvSource({"sender, 403, Forbidden: requires ADMIN role", "broken, 500, delivery-service returned status 500"})
    void viewFleetCarriesTheDownstreamError(final String sessionId, final int status, final String error) {
        final JsonObject result = proxy.viewFleet(sessionId);

        assertEquals(status, result.getInteger("_statusCode"));
        assertEquals(error, result.getString("error"));
    }

    @Test
    void viewSchedulingForwardsTheDroneFilterOnlyWhenGiven() {
        assertEquals("DRN-2", proxy.viewScheduling("DRN-2", "admin-1")
                .getJsonArray("scheduling").getJsonObject(0).getString("droneId"));
        assertNull(proxy.viewScheduling(" ", "admin-1")
                .getJsonArray("scheduling").getJsonObject(0).getString("droneId"));
    }

    @Test
    void anUnreachableDeliveryServiceIsDownAndFailsTheAdminViews() throws Exception {
        assertTrue(proxy.pingHealth().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS));

        final HttpServer server = vertx.createHttpServer().requestHandler(req -> req.response().end()).listen(0)
                .toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
        final int closedPort = server.actualPort();
        server.close().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
        final DeliveryServiceProxy offline = new DeliveryServiceProxy(vertx, webClient, null, HOST,
                closedPort, closedPort, KafkaTestSupport.brokerAddress());

        assertFalse(offline.pingHealth().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS));
        assertThrows(RuntimeException.class, () -> offline.viewFleet("admin-1"));
    }

    private static void await(final CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for the delivery-service stub");
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while setting up the stub", e);
        }
    }
}
