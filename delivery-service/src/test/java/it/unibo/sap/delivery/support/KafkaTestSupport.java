package it.unibo.sap.delivery.support;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.kafka.client.consumer.KafkaConsumer;
import org.testcontainers.kafka.ConfluentKafkaContainer;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Helper per i test di integrazione che richiedono un broker Kafka reale: un container Testcontainers
 * condiviso dalla JVM, avviato al primo uso e rimosso da Testcontainers quando la JVM termina.
 */
public final class KafkaTestSupport {

    private static final ConfluentKafkaContainer KAFKA = new ConfluentKafkaContainer("confluentinc/cp-kafka:8.4.1");

    static {
        KAFKA.start();
    }

    private KafkaTestSupport() {
    }

    public static String brokerAddress() {
        return KAFKA.getBootstrapServers();
    }

    public static KafkaConsumer<String, String> consumer(final Vertx vertx, final String topic,
                                                         final Consumer<JsonObject> handler) {
        return consumer(vertx, Set.of(topic), handler);
    }

    public static KafkaConsumer<String, String> consumer(final Vertx vertx, final Set<String> topics,
                                                         final Consumer<JsonObject> handler) {
        final Map<String, String> cfg = new HashMap<>();
        cfg.put("bootstrap.servers", brokerAddress());
        cfg.put("key.deserializer", "org.apache.kafka.common.serialization.StringDeserializer");
        cfg.put("value.deserializer", "org.apache.kafka.common.serialization.StringDeserializer");
        cfg.put("group.id", "test-" + UUID.randomUUID());
        cfg.put("auto.offset.reset", "earliest");
        cfg.put("enable.auto.commit", "true");
        final KafkaConsumer<String, String> consumer = KafkaConsumer.create(vertx, cfg);
        consumer.handler(rec -> handler.accept(new JsonObject(rec.value())));
        consumer.subscribe(topics);
        return consumer;
    }
}
