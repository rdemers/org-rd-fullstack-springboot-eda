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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Lifecycle tests of a KafkaSandbox built BY THE TEST (no Spring context): each test starts
 * its own embedded broker and stops it, so they do not depend on the shared application broker.
 */
@DisplayName("KAFKA toolbox, sandbox lifecycle tests (own embedded broker).")
public class T2900_KafkaSandboxLifecycle_UT_Tests {

    @Test
    @DisplayName("stop() releases everything even with a monitor left running, and the sandbox restarts.")
    void stopWithLeakedMonitorThenRestart() throws Exception {
        KafkaSandbox sandbox = KafkaSandbox.builder()
            .addTopic("T2900-topic-1")
            .autoStart(true)
            .build();

        try {
            assertTrue(sandbox.isStarted());

            // Monitors deliberately NOT stopped (one running, one never started): stop() used to
            // throw a ConcurrentModificationException and leave the broker running.
            sandbox.getConsumerGroupMonitor().startMonitoring(List.of("T2900-group"), 100);
            sandbox.getConsumerGroupMonitor();
            sandbox.getProducer("T2900-topic-1");
            sandbox.getKafkaTemplate("T2900-topic-1");

            assertDoesNotThrow(sandbox::stop);
            assertFalse(sandbox.isStarted());

            // Restart: the registry is kept and synchronised again with a NEW broker.
            sandbox.start();
            assertTrue(sandbox.isStarted());
            assertTrue(sandbox.getTopics().contains("T2900-topic-1"));
            sandbox.getKafkaTemplate("T2900-topic-1").send("T2900-topic-1", "after restart").get(10, TimeUnit.SECONDS);
        } finally {
            sandbox.close();
        }
    }

    @Test
    @DisplayName("A shared DLT is created once; publishToDlt() does not modify the consumed record.")
    void sharedDltAndPublishToDlt() throws Exception {
        try (KafkaSandbox sandbox = KafkaSandbox.builder().autoStart(true).build()) {
            sandbox.addTopic("T2900-a", "T2900-common-dlt", 1, (short) 1);
            sandbox.addTopic("T2900-b", "T2900-common-dlt", 1, (short) 1);
            assertTrue(sandbox.getTopics().containsAll(List.of("T2900-a", "T2900-b", "T2900-common-dlt")));

            ConsumerRecord<String, String> source = new ConsumerRecord<>("T2900-a", 0, 0L, "k", "v");
            assertTrue(sandbox.publishToDlt("T2900-a", source, new IllegalStateException("boom")));
            // Second call on the SAME record: used to fail ("headers are read-only").
            assertTrue(sandbox.publishToDlt("T2900-a", source, new IllegalStateException("boom")));

            // The consumed record is untouched.
            assertNull(source.headers().lastHeader(KafkaConstants.CST_HEADER_FLINK_DLT_CAUSE));

            // Both copies are in the DLT, with the cause header.
            try (KafkaConsumer<String, String> consumer = sandbox.createConsumer(null, "T2900-common-dlt")) {
                TopicPartition tp = new TopicPartition("T2900-common-dlt", 0);
                consumer.assign(List.of(tp));
                consumer.seekToBeginning(List.of(tp));

                int received = 0;
                long deadline = System.currentTimeMillis() + 10_000;
                while (received < 2 && System.currentTimeMillis() < deadline) {
                    ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(200));
                    for (ConsumerRecord<String, String> r : records) {
                        Header cause = r.headers().lastHeader(KafkaConstants.CST_HEADER_FLINK_DLT_CAUSE);
                        assertNotNull(cause);
                        assertArrayEquals("boom".getBytes(StandardCharsets.UTF_8), cause.value());
                        received++;
                    }
                }
                assertEquals(2, received);
            }

            // A topic without DLT: nothing is published.
            sandbox.addTopic("T2900-no-dlt", 1, (short) 1);
            assertFalse(sandbox.publishToDlt("T2900-no-dlt",
                new ConsumerRecord<>("T2900-no-dlt", 0, 0L, "k", "v"), null));
        }
    }

    @Test
    @DisplayName("External broker: a missing topic with autoCreateTopic=false fails at start, cleanly.")
    void externalWithoutAutoCreate() {
        try (KafkaSandbox embedded = KafkaSandbox.builder().autoStart(true).build()) {
            KafkaSandbox external = KafkaSandbox.builder()
                .bootstrapServers(embedded.getBootstrapServers())
                .autoCreateTopic(false)
                .addTopic("T2900-missing-topic")
                .build();

            assertThrows(IllegalStateException.class, external::start);
            assertFalse(external.isStarted(), "A failed start must not leave the sandbox started.");
        }
    }

    @Test
    @DisplayName("seekConsumerGroupOffsets() commits exactly the requested offsets (clamped to the log end).")
    void seekCommitsRequestedOffsets() throws Exception {
        try (KafkaSandbox sandbox = KafkaSandbox.builder().autoStart(true).build()) {
            sandbox.addTopic("T2900-seek", 2, (short) 1);
            var producer = sandbox.<String, String>getProducer("T2900-seek");
            for (int i = 0; i < 10; i++) {
                producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>("T2900-seek", 0, "k", "v" + i));
                producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>("T2900-seek", 1, "k", "v" + i));
            }
            producer.flush();

            sandbox.seekConsumerGroupOffsets("T2900-seek", "T2900-seek-group", java.util.Map.of(0, 3L, 1, 99L));

            try (ConsumerGroupMonitor monitor = sandbox.getConsumerGroupMonitor()) {
                ConsumerGroupInfo info = monitor.getConsumerGroupInfo("T2900-seek-group");
                assertEquals(3L,  info.offsets().get(new TopicPartition("T2900-seek", 0)).committedOffset());
                assertEquals(7L,  info.offsets().get(new TopicPartition("T2900-seek", 0)).lag());
                assertEquals(10L, info.offsets().get(new TopicPartition("T2900-seek", 1)).committedOffset()); // Clamped.
                assertEquals(0L,  info.offsets().get(new TopicPartition("T2900-seek", 1)).lag());
            }
        }
    }
}
