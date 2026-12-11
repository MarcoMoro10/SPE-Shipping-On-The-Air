package it.unibo.sap.gateway.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClient;
import it.unibo.sap.gateway.application.AccountService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration test of the gateway's health endpoints. {@code GET /api/v1/health} is the aggregated
 * READINESS probe: 200/UP only when both downstream account/delivery are UP, otherwise 503/DOWN (so an
 * operator can diagnose a down dependency). {@code GET /api/v1/health/live} is the LIVENESS probe used by
 * autoheal/compose: it always answers 200 without touching the downstreams, so a down dependency never
 * triggers a restart of the gateway (which is not the faulty component).
 */
@Tag("integration")
class GatewayHealthIntegrationTest {

    private static final String HOST = "localhost";
    private static int accountStubPort;
    private static int deliveryStubPort;
    private static int gatewayPort;
    private static int sessionStubPort;

    private static final AtomicBoolean DELIVERY_HEALTHY = new AtomicBoolean(true);

    private static Vertx vertx;
    private static WebClient webClient;

    @BeforeAll
    static void startSystem() {
        vertx = Vertx.vertx();
        accountStubPort = startStubHealthServer(() -> true);
        deliveryStubPort = startStubHealthServer(DELIVERY_HEALTHY::get);
        sessionStubPort = startStubHealthServer(() -> true);
        startGateway();
        webClient = WebClient.create(vertx);
    }

    @AfterAll
    static void stopSystem() {
        if (vertx != null) {
            final CountDownLatch latch = new CountDownLatch(1);
            vertx.close().onComplete(ar -> latch.countDown());
            await(latch);
        }
    }

    private static int startStubHealthServer(final java.util.function.BooleanSupplier healthy) {
        final Router router = Router.router(vertx);
        router.get("/api/v1/health").handler(ctx -> {
            if (healthy.getAsBoolean()) {
                ctx.response().setStatusCode(200).putHeader("Content-Type", "application/json")
                        .end(new JsonObject().put("status", "UP").encode());
            } else {
                ctx.response().setStatusCode(503).end();
            }
        });
        return vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().join().actualPort();
    }

    private static void startGateway() {
        final WebClient gatewayClient = WebClient.create(vertx);
        final AccountService accountProxy =
                new AccountServiceProxy(gatewayClient, HOST, accountStubPort);
        final SessionServiceProxy sessionProxy =
                new SessionServiceProxy(gatewayClient, HOST, sessionStubPort);
        final DeliveryServiceProxy deliveryProxy = new DeliveryServiceProxy(
                vertx, gatewayClient, sessionProxy, HOST, deliveryStubPort, deliveryStubPort,
                it.unibo.sap.gateway.support.KafkaTestSupport.brokerAddress());
        final var controller = new APIGatewayController(
                accountProxy, deliveryProxy, sessionProxy, HOST, 0);

        final CountDownLatch latch = new CountDownLatch(1);
        vertx.deployVerticle(controller).onComplete(ar -> latch.countDown());
        await(latch);
        gatewayPort = controller.port();
    }

    @Test
    void readinessIs200AndUpWhenAllDownstreamsAreUp() throws Exception {
        DELIVERY_HEALTHY.set(true);
        final JsonObject body = getGatewayHealth();

        assertEquals(200, body.getInteger("statusCode"));
        assertEquals("UP", body.getString("status"));
        final Map<String, String> checks = checksByName(body.getJsonArray("checks"));
        assertEquals("UP", checks.get("account-service"));
        assertEquals("UP", checks.get("delivery-service"));
        assertEquals("UP", checks.get("session-service"));
    }

    @Test
    void readinessIs503AndDownWhenADependencyIsDown() throws Exception {
        DELIVERY_HEALTHY.set(false);
        final JsonObject body = getGatewayHealth();

        assertEquals(503, body.getInteger("statusCode"), "readiness must fail when a dependency is down");
        assertEquals("DOWN", body.getString("status"));
        final Map<String, String> checks = checksByName(body.getJsonArray("checks"));
        assertEquals("UP", checks.get("account-service"));
        assertEquals("DOWN", checks.get("delivery-service"), "a down dependency must be reported DOWN");
    }

    @Test
    void livenessIs200EvenWhenADependencyIsDown() throws Exception {
        DELIVERY_HEALTHY.set(false);
        final CompletableFuture<JsonObject> response = new CompletableFuture<>();
        webClient.get(gatewayPort, HOST, "/api/v1/health/live").send().onComplete(ar -> {
            if (ar.succeeded()) {
                response.complete(new JsonObject()
                        .put("statusCode", ar.result().statusCode())
                        .mergeIn(ar.result().bodyAsJsonObject()));
            } else {
                response.completeExceptionally(ar.cause());
            }
        });
        final JsonObject result = response.get(15, TimeUnit.SECONDS);

        assertEquals(200, result.getInteger("statusCode"), "liveness must stay 200 regardless of dependencies");
        assertEquals("UP", result.getString("status"));
    }

    private JsonObject getGatewayHealth() throws Exception {
        final CompletableFuture<JsonObject> response = new CompletableFuture<>();
        webClient.get(gatewayPort, HOST, "/api/v1/health").send().onComplete(ar -> {
            if (ar.succeeded()) {
                response.complete(new JsonObject()
                        .put("statusCode", ar.result().statusCode())
                        .mergeIn(ar.result().bodyAsJsonObject()));
            } else {
                response.completeExceptionally(ar.cause());
            }
        });
        return response.get(15, TimeUnit.SECONDS);
    }

    private static Map<String, String> checksByName(final JsonArray checks) {
        final Map<String, String> byName = new HashMap<>();
        for (int i = 0; i < checks.size(); i++) {
            final JsonObject check = checks.getJsonObject(i);
            byName.put(check.getString("name"), check.getString("status"));
        }
        return byName;
    }

    private static void await(final CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out setting up the gateway health test system");
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while setting up the test system", e);
        }
    }
}
