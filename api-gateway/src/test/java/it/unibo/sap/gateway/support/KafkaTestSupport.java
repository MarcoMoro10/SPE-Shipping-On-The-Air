package it.unibo.sap.gateway.support;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.kafka.client.consumer.KafkaConsumer;
import io.vertx.kafka.client.producer.KafkaProducer;
import io.vertx.kafka.client.producer.KafkaProducerRecord;
import org.testcontainers.kafka.ConfluentKafkaContainer;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Helper per i test di integrazione del gateway che richiedono un broker Kafka reale: un container
 * Testcontainers condiviso dalla JVM, avviato al primo uso e rimosso da Testcontainers quando la JVM termina.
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

    public static KafkaProducer<String, String> producer(final Vertx vertx) {
        final Map<String, String> cfg = new HashMap<>();
        cfg.put("bootstrap.servers", brokerAddress());
        cfg.put("key.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        cfg.put("value.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        cfg.put("acks", "1");
        return KafkaProducer.create(vertx, cfg);
    }

    public static void post(final KafkaProducer<String, String> producer, final String topic,
                            final JsonObject payload) {
        producer.send(KafkaProducerRecord.create(topic,
                payload.copy().put("timestamp", Instant.now().toString()).encode()));
    }

    public static KafkaConsumer<String, String> consumer(final Vertx vertx, final String topic,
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
        consumer.subscribe(topic);
        return consumer;
    }
}
