package it.unibo.sap.delivery.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import io.vertx.core.buffer.Buffer;
import it.unibo.sap.delivery.application.CreateDeliveryCommand;
import it.unibo.sap.delivery.application.DeliveryService;
import it.unibo.sap.delivery.application.DeliveryServiceImpl;
import it.unibo.sap.delivery.infrastructure.fleet.FleetModule;
import it.unibo.sap.delivery.infrastructure.fleet.FleetSeeder;
import it.unibo.sap.delivery.infrastructure.fleet.InMemoryDroneRepository;
import it.unibo.sap.delivery.support.FakeGeocodingPort;
import it.unibo.sap.delivery.support.FakeSessionValidator;
import it.unibo.sap.delivery.support.InMemoryDeliveryRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class FleetMonitoringAuthorizationTest {

    private static final String HOST = "localhost";
    private static final String FLEET = "/api/v1/admin/fleet";
    private static final String SCHEDULING = "/api/v1/admin/scheduling";
    private static int port;

    private static Vertx vertx;
    private static WebClient webClient;
    private static FleetModule fleetModule;
    private static String scheduledDeliveryId;

    @BeforeAll
    static void startService() throws Exception {
        vertx = Vertx.vertx();
        final InMemoryDroneRepository drones = new InMemoryDroneRepository();
        FleetSeeder.seed(drones);
        fleetModule = new FleetModule(drones, 0.01);
        final DeliveryService deliveryService = new DeliveryServiceImpl(
                new InMemoryDeliveryRepository(), fleetModule, new FakeGeocodingPort(),
                new InMemoryTrackingSessionRegistry());
        scheduledDeliveryId = deliveryService.createDelivery(new CreateDeliveryCommand("user-1", 2.0,
                "via Emilia", 9, "via Veneto", 5, false, LocalDateTime.now().plusDays(1), 60)).deliveryId();
        final RequestAuthorizer authorizer = new RequestAuthorizer(new FakeSessionValidator());

        final CompletableFuture<Void> deployed = new CompletableFuture<>();
        final var controller = new FleetMonitoringController(deliveryService, authorizer, 0);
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

    private HttpResponse<Buffer> get(final String path, final String sessionId) throws Exception {
        final CompletableFuture<HttpResponse<Buffer>> future = new CompletableFuture<>();
        var request = webClient.get(port, HOST, path);
        if (sessionId != null) {
            request = request.putHeader("X-Session-Id", sessionId);
        }
        request.send().onComplete(ar -> {
            if (ar.succeeded()) {
                future.complete(ar.result());
            } else {
                future.completeExceptionally(ar.cause());
            }
        });
        return future.get(15, TimeUnit.SECONDS);
    }

    @Test
    void aSenderIsForbiddenFromTheAdminFleetView() throws Exception {
        final HttpResponse<Buffer> response = get(FLEET, "user-1");   // FakeSessionValidator => SENDER
        assertEquals(403, response.statusCode());
        assertEquals("Forbidden: requires ADMIN role",
                response.bodyAsJsonObject().getString("error"));
    }

    @Test
    void anAdminSeesEveryDroneWithItsPosition() throws Exception {
        final HttpResponse<Buffer> response = get(FLEET, "admin-1");

        assertEquals(200, response.statusCode());
        final JsonArray fleet = response.bodyAsJsonArray();
        assertEquals(3, fleet.size());
        assertNotNull(fleet.getJsonObject(0).getJsonObject("position").getDouble("latitude"));
    }

    @Test
    void anAdminSeesTheScheduledDeliveriesOfADrone() throws Exception {
        final JsonArray all = get(SCHEDULING, "admin-1").bodyAsJsonArray();
        assertEquals(1, all.size());
        final JsonObject scheduled = all.getJsonObject(0);
        assertEquals(scheduledDeliveryId, scheduled.getString("deliveryId"));
        assertEquals("SCHEDULED", scheduled.getString("status"));
        assertNotNull(scheduled.getString("scheduledAt"));

        final String droneId = scheduled.getString("droneId");
        assertEquals(1, get(SCHEDULING + "?droneId=" + droneId, "admin-1").bodyAsJsonArray().size());
        assertEquals(0, get(SCHEDULING + "?droneId=DRN-NONE", "admin-1").bodyAsJsonArray().size());
    }

    @Test
    void withoutAnIdentityTheAdminViewIsRejected() throws Exception {
        assertEquals(401, get(FLEET, null).statusCode());
    }
}
