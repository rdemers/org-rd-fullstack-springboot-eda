/*
 * Copyright 2026; Réal Demers.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.rd.fullstack.springbooteda.util.kafka;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fast unit tests (no broker, no Spring context) for TopicConfig, the topic registry
 * (AbstractTopicHandler) and ConfigProvider.
 */
@DisplayName("KAFKA toolbox, topic registry and configuration unit tests (no broker).")
public class T2050_KafkaTopicRegistry_UT_Tests {

    private static TopicConfig topic(String name, String dlt) {
        return new TopicConfig(name, dlt, 3, (short) 1,
            StringSerializer.class, StringSerializer.class,
            StringDeserializer.class, StringDeserializer.class);
    }

    /** Registry whose broker synchronisation (postProcess) can be made to fail. */
    private static final class FailingHandler extends AbstractTopicHandler<FailingHandler> {
        boolean failPostProcess = false;

        @Override
        public void preProcess(TopicConfig topicConfig) { /* Nothing. */ }

        @Override
        public void postProcess(TopicConfig topicConfig) {
            if (failPostProcess)
                throw new IllegalStateException("Simulated broker failure.");
        }
    }

    // ---------------------------------------------------------------------------------------
    // TopicConfig.
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("Invalid and reserved topic names are rejected.")
    void invalidNames() {
        assertThrows(IllegalArgumentException.class, () -> topic(" ", ""));
        assertThrows(IllegalArgumentException.class, () -> topic("bad name", ""));
        assertThrows(IllegalArgumentException.class, () -> topic(".", ""));
        assertThrows(IllegalArgumentException.class, () -> topic("..", ""));
        assertThrows(IllegalArgumentException.class, () -> topic("a".repeat(250), ""));
        assertThrows(IllegalArgumentException.class, () -> topic("__consumer_offsets", ""));
        assertThrows(IllegalArgumentException.class, () -> topic("ok", "__transaction_state"));
        assertThrows(IllegalArgumentException.class, () -> topic("ok", "bad dlt"));
        assertDoesNotThrow(() -> topic("a".repeat(249), ""));
    }

    @Test
    @DisplayName("A topic cannot be its own DLT; a blank DLT means no DLT.")
    void dltRules() {
        assertThrows(IllegalArgumentException.class, () -> topic("same", "same"));
        assertEquals(KafkaConstants.CST_NO_DLT, topic("t", "   ").dltName());
    }

    @Test
    @DisplayName("Retry attempts: 0 (no retry) is allowed, negative values are not.")
    void retryAttempts() {
        assertDoesNotThrow(() -> new TopicConfig("t", "", 1, (short) 1, 0, 100,
            StringSerializer.class, StringSerializer.class,
            StringDeserializer.class, StringDeserializer.class, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new TopicConfig("t", "", 1, (short) 1, -1, 100,
            StringSerializer.class, StringSerializer.class,
            StringDeserializer.class, StringDeserializer.class, Map.of(), Map.of()));
    }

    // ---------------------------------------------------------------------------------------
    // Registry (AbstractTopicHandler, through the Builder and a test handler).
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("A topic and its DLT are registered; a duplicate topic is rejected.")
    void registerAndDuplicate() {
        KafkaSandbox.Builder builder = KafkaSandbox.builder().addTopic("orders", "orders-dlt");
        assertTrue(builder.getTopicRegistry().containsKey("orders"));
        assertTrue(builder.getTopicRegistry().containsKey("orders-dlt"));

        assertThrows(IllegalArgumentException.class, () -> builder.addTopic("orders"));
        assertThrows(IllegalArgumentException.class, () -> builder.getTopicConfig("unknown"));
    }

    @Test
    @DisplayName("A DLT can be shared by several topics (it used to leave a half-registered topic).")
    void sharedDlt() {
        KafkaSandbox.Builder builder = KafkaSandbox.builder()
            .addTopic("orders",   "common-dlt")
            .addTopic("payments", "common-dlt");

        Map<String, TopicConfig> registry = builder.getTopicRegistry();
        assertEquals(3, registry.size());
        assertEquals("common-dlt", builder.getTopicConfig("payments").dltName());
    }

    @Test
    @DisplayName("A failed broker synchronisation rolls back exactly what was inserted.")
    void rollback() {
        FailingHandler handler = new FailingHandler();
        handler.addTopic("shared", KafkaConstants.CST_NO_DLT);

        handler.failPostProcess = true;
        assertThrows(IllegalStateException.class, () -> handler.addTopic("a", "a-dlt"));
        assertFalse(handler.getTopicRegistry().containsKey("a"));
        assertFalse(handler.getTopicRegistry().containsKey("a-dlt"));

        // The DLT existed BEFORE the call: it must survive the rollback.
        assertThrows(IllegalStateException.class, () -> handler.addTopic("b", "shared"));
        assertFalse(handler.getTopicRegistry().containsKey("b"));
        assertTrue(handler.getTopicRegistry().containsKey("shared"));
    }

    // ---------------------------------------------------------------------------------------
    // Sandbox not started.
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("A sandbox that is not started refuses to work, and stop() is a no-op.")
    void notStarted() {
        KafkaSandbox sandbox = KafkaSandbox.builder().addTopic("t1").build(); // autoStart = false
        assertFalse(sandbox.isStarted());
        assertThrows(IllegalStateException.class, () -> sandbox.getProducer("t1"));
        assertThrows(IllegalStateException.class, () -> sandbox.getKafkaTemplate("t1"));
        assertThrows(IllegalStateException.class, () -> sandbox.addTopic("t2"));
        assertThrows(IllegalStateException.class, sandbox::getConsumerGroupMonitor);
        assertDoesNotThrow(sandbox::stop);
        assertEquals("KafkaSandbox[", sandbox.toString().substring(0, 13));
    }

    // ---------------------------------------------------------------------------------------
    // ConfigProvider.
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("Producer/consumer configurations: defaults, transactions and topic overrides.")
    void configProvider() {
        TopicConfig tc = new TopicConfig("t", "", 1, (short) 1, 1, 100,
            StringSerializer.class, StringSerializer.class,
            StringDeserializer.class, StringDeserializer.class,
            Map.of(ProducerConfig.LINGER_MS_CONFIG, 42), Map.of(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 7));

        Map<String, Object> p = ConfigProvider.buildProducerConfig("h:1", tc);
        assertEquals("h:1", p.get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG));
        assertEquals(42, p.get(ProducerConfig.LINGER_MS_CONFIG));
        assertFalse(p.containsKey(ProducerConfig.TRANSACTIONAL_ID_CONFIG));

        Map<String, Object> trx = ConfigProvider.buildTransactionalProducerConfig("h:1", tc, "trx-1");
        assertEquals("trx-1", trx.get(ProducerConfig.TRANSACTIONAL_ID_CONFIG));
        assertEquals(true, trx.get(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG));
        assertThrows(IllegalArgumentException.class, () -> ConfigProvider.buildTransactionalProducerConfig("h:1", tc, " "));

        Map<String, Object> c = ConfigProvider.buildConsumerConfig("h:1", "g", tc);
        assertEquals("g", c.get(ConsumerConfig.GROUP_ID_CONFIG));
        assertEquals(7, c.get(ConsumerConfig.MAX_POLL_RECORDS_CONFIG));
        assertEquals(KafkaConstants.CST_ISOLATION_LEVEL_CONFIG, c.get(ConsumerConfig.ISOLATION_LEVEL_CONFIG));
        assertEquals(false, c.get(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG));
    }
}
