package it.unibo.sap.delivery.infrastructure;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClient;
import it.unibo.sap.delivery.application.SessionValidatorPort.ValidatedCaller;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The {@link SessionValidatorProxy} against a stub session-service: a live session resolves to its caller,
 * an unknown session or an unreachable service to no caller.
 */
class SessionValidatorProxyTest {

    private static final String HOST = "localhost";

    private static Vertx vertx;
    private static WebClient webClient;
    private static int sessionPort;

    @BeforeAll
    static void startSessionStub() throws Exception {
        vertx = Vertx.vertx();
        webClient = WebClient.create(vertx);
        final Router router = Router.router(vertx);
        router.get("/api/v1/user-sessions/:sessionId").handler(ctx -> {
            if ("s-1".equals(ctx.pathParam("sessionId"))) {
                ctx.json(new JsonObject().put("accountId", "acc-1").put("role", "SENDER"));
            } else {
                ctx.response().setStatusCode(401).end();
            }
        });
        sessionPort = listen(vertx.createHttpServer().requestHandler(router)).actualPort();
    }

    @AfterAll
    static void stopSessionStub() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }

    @Test
    void aLiveSessionResolvesToItsCaller() {
        assertEquals(Optional.of(new ValidatedCaller("acc-1", "SENDER")),
                new SessionValidatorProxy(webClient, HOST, sessionPort).validate("s-1"));
    }

    @Test
    void anUnknownSessionHasNoCaller() {
        assertEquals(Optional.empty(), new SessionValidatorProxy(webClient, HOST, sessionPort).validate("expired"));
    }

    @Test
    void anUnreachableSessionServiceValidatesNoSession() throws Exception {
        final HttpServer server = listen(vertx.createHttpServer().requestHandler(req -> req.response().end()));
        final int closedPort = server.actualPort();
        server.close().toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);

        assertEquals(Optional.empty(), new SessionValidatorProxy(webClient, HOST, closedPort).validate("s-1"));
    }

    private static HttpServer listen(final HttpServer server) throws Exception {
        return server.listen(0).toCompletionStage().toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
}
