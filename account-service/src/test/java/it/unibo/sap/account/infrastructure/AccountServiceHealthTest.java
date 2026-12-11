package it.unibo.sap.account.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import it.unibo.sap.account.application.AccountServiceImpl;
import it.unibo.sap.account.support.InMemoryAccountRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Integration test of the account-service HTTP adapter: {@code GET /api/v1/health} answers 200
 * with {@code {"status":"UP"}}, malformed registrations are rejected and accounts are looked up by id.
 */
class AccountServiceHealthTest {

    private static final String HOST = "localhost";
    private static int port;

    private static Vertx vertx;
    private static WebClient webClient;

    @BeforeAll
    static void startService() throws Exception {
        vertx = Vertx.vertx();
        final var controller = new AccountServiceController(
                new AccountServiceImpl(new InMemoryAccountRepository()), 0);
        vertx.deployVerticle(controller).toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
        port = controller.port();
        webClient = WebClient.create(vertx);
    }

    @AfterAll
    static void stopService() throws Exception {
        if (vertx != null) {
            vertx.close().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
        }
    }

    @Test
    void healthEndpointReportsUp() throws Exception {
        final HttpResponse<Buffer> response = send(HttpMethod.GET, "/api/v1/health", null);

        assertEquals(200, response.statusCode());
        assertEquals("UP", response.bodyAsJsonObject().getString("status"));
    }

    @Test
    void aRegistrationWithoutPasswordIsRejected() throws Exception {
        final HttpResponse<Buffer> response =
                send(HttpMethod.POST, "/api/v1/accounts", new JsonObject().put("username", "no-password"));

        assertEquals(400, response.statusCode());
        assertEquals("Missing or malformed username/password", response.bodyAsJsonObject().getString("error"));
    }

    @Test
    void aRegistrationWithoutBodyIsRejected() throws Exception {
        assertEquals(400, send(HttpMethod.POST, "/api/v1/accounts", null).statusCode());
    }

    @Test
    void aRegisteredAccountCanBeLookedUpById() throws Exception {
        final String accountId = send(HttpMethod.POST, "/api/v1/accounts",
                new JsonObject().put("username", "lookup").put("password", "Secret#123"))
                .bodyAsJsonObject().getString("accountId");

        final HttpResponse<Buffer> response = send(HttpMethod.GET, "/api/v1/accounts/" + accountId, null);

        assertEquals(200, response.statusCode());
        final JsonObject account = response.bodyAsJsonObject();
        assertEquals("lookup", account.getString("username"));
        assertEquals("SENDER", account.getString("role"));
        assertNotNull(account.getLong("whenCreated"));
    }

    @Test
    void anUnknownAccountIsNotFound() throws Exception {
        final HttpResponse<Buffer> response = send(HttpMethod.GET, "/api/v1/accounts/acc-unknown", null);

        assertEquals(404, response.statusCode());
        assertEquals("Account not found", response.bodyAsJsonObject().getString("error"));
    }

    private static HttpResponse<Buffer> send(final HttpMethod method, final String path, final JsonObject body)
            throws Exception {
        final var request = webClient.request(method, port, HOST, path);
        return (body == null ? request.send() : request.sendJsonObject(body))
                .toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
}
