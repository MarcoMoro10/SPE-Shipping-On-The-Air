package it.unibo.sap.delivery.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.WebClient;
import it.unibo.sap.delivery.application.DeliveryService;
import it.unibo.sap.delivery.application.DeliveryServiceImpl;
import it.unibo.sap.delivery.application.TrackingSessionRegistry;
import it.unibo.sap.delivery.infrastructure.fleet.FleetModule;
import it.unibo.sap.delivery.infrastructure.fleet.InMemoryDroneRepository;
import it.unibo.sap.delivery.support.FakeGeocodingPort;
import it.unibo.sap.delivery.support.FakeSessionValidator;
import it.unibo.sap.delivery.support.InMemoryDeliveryRepository;
import it.unibo.sap.delivery.support.KafkaTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration test of the delivery-service health endpoint: {@code GET /api/v1/health} answers 200
 * with {@code {"status":"UP"}}.
 */
@Tag("integration")
class DeliveryServiceHealthTest {

    private static final String HOST = "localhost";
    private static int port;

    private static Vertx vertx;
    private static WebClient webClient;
    private static FleetModule fleetModule;

    @BeforeAll
    static void startService() throws Exception {
        vertx = Vertx.vertx();
        final TrackingSessionRegistry trackingRegistry = new InMemoryTrackingSessionRegistry();
        fleetModule = new FleetModule(new InMemoryDroneRepository(), 0.01);
        final DeliveryService deliveryService = new DeliveryServiceImpl(
                new InMemoryDeliveryRepository(), fleetModule, new FakeGeocodingPort(), trackingRegistry);

        final CompletableFuture<Void> deployed = new CompletableFuture<>();
        final RequestAuthorizer authorizer = new RequestAuthorizer(new FakeSessionValidator());
        final var controller =
                new DeliveryServiceController(deliveryService, authorizer, 0, KafkaTestSupport.brokerAddress());
        vertx.deployVerticle(controller)
                .onComplete(ar -> deployed.complete(null));
        deployed.get(15, TimeUnit.SECONDS);
        port = controller.port();
        webClient = WebClient.create(vertx);
    }

    @AfterAll
    static void stopService() throws Exception {
        if (fleetModule != null) {
            fleetModule.stop();
        }
        if (vertx != null) {
            final CompletableFuture<Void> closed = new CompletableFuture<>();
            vertx.close().onComplete(ar -> closed.complete(null));
            closed.get(15, TimeUnit.SECONDS);
        }
    }

    @Test
    void healthEndpointReportsUp() throws Exception {
        final CompletableFuture<JsonObject> response = new CompletableFuture<>();
        webClient.get(port, HOST, "/api/v1/health").send().onComplete(ar -> {
            if (ar.succeeded()) {
                response.complete(new JsonObject()
                        .put("statusCode", ar.result().statusCode())
                        .put("body", ar.result().bodyAsJsonObject()));
            } else {
                response.completeExceptionally(ar.cause());
            }
        });
        final JsonObject result = response.get(15, TimeUnit.SECONDS);

        assertEquals(200, result.getInteger("statusCode"));
        assertEquals("UP", result.getJsonObject("body").getString("status"));
    }
}
