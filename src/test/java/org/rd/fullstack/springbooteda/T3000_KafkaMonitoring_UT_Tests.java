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
package org.rd.fullstack.springbooteda;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.util.kafka.ConsumerGroupInfo;
import org.rd.fullstack.springbooteda.util.kafka.ConsumerGroupMonitor;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.rd.fullstack.springbooteda.util.kafka.LagAlertEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Monitoring lag demo and tests.")
public class T3000_KafkaMonitoring_UT_Tests {
    private static final Logger logger =
        LoggerFactory.getLogger(T3000_KafkaMonitoring_UT_Tests.class);

    @Autowired
    private KafkaSandbox kafkaSandbox;

    private static final int    CST_NBR_PARTITIONS = 3;
    private static final int    CST_NBR_MSG_PER_PARTITION = 10;

    // Specific names (shared Spring context and broker). The "live" group has an active member:
    // its offsets cannot be changed administratively, so it is NOT reused by the second test.
    private static final String CST_GROUP_LIVE = "T3000-group-live";
    private static final String CST_GROUP_1    = "T3000-group-1";
    private static final String CST_GROUP_2    = "T3000-group-2";

    @Test
    @Order(1)
    public void kafkaMonitoringDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T3000-topic-1";

        CopyOnWriteArrayList<LagAlertEvent> alerts = new CopyOnWriteArrayList<>();
        kafkaSandbox.addTopic(CST_TOPIC_NAME, CST_NBR_PARTITIONS, (short)1);

        // close() (try-with-resources): stops the monitor even if the test fails.
        try (ConsumerGroupMonitor consumerGroupMonitor = kafkaSandbox.getConsumerGroupMonitor()) {
            consumerGroupMonitor.setLagThreshold(CST_GROUP_LIVE, 1);
            consumerGroupMonitor.addLagAlertListener(CST_GROUP_LIVE, alerts::add);
            consumerGroupMonitor.startMonitoring(List.of(CST_GROUP_LIVE), 100);

            // Send 9 messages: at least one partition holds 3 messages or more.
            Producer<String, String> producer = kafkaSandbox.getProducer(CST_TOPIC_NAME);
            for (int iii = 0; iii < 9; iii++) {
                producer.send(new ProducerRecord<>(CST_TOPIC_NAME, "key-" + (iii%3), "message-" + iii));
            }
            producer.flush();

            // A SLOW consumer of the MONITORED group (it was the default group before, so the
            // monitored group never had any offset and no alert could ever be raised).
            // After its first commit on a partition holding 3+ messages, the lag is >= 2 > 1.
            kafkaSandbox.setupMessageListener(CST_TOPIC_NAME, CST_GROUP_LIVE, (record, ack) -> {
                logger.info("Received message: {}.", record.value());
                ack.acknowledge();
                try {
                    Thread.sleep(300); // Artificial lag, observed by the monitor (polls every 100 ms).
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });

            try {
                await().atMost(20, TimeUnit.SECONDS).until(() -> !alerts.isEmpty());
                assertFalse(alerts.isEmpty(), "Expected lag alerts to be triggered.");
            } finally {
                kafkaSandbox.removeMessageListener(CST_TOPIC_NAME, CST_GROUP_LIVE);
            }

            logger.info("Alerts triggered.");
            alerts.forEach(a -> {
                logger.info("ALERT: Group={}, Topic={}, Partition={}, Lag={}.",
                        a.groupId(), a.partition().topic(),
                        a.partition().partition(), a.lag());
                assertEquals(CST_GROUP_LIVE, a.groupId());
                assertTrue(a.lag() > 1);
            });
        }
    }

    @Test
    @Order(2)
    public void kafkaMonitoringLagDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T3000-topic-2";

        kafkaSandbox.addTopic(CST_TOPIC_NAME, CST_NBR_PARTITIONS, (short)1);

        // Publish 10 messages per partition: log-end-offset = 10 on every partition.
        Producer<String, String> producer = kafkaSandbox.getProducer(CST_TOPIC_NAME);
        for (int ppp = 0; ppp < CST_NBR_PARTITIONS; ppp++) {
            for (int iii = 0; iii < CST_NBR_MSG_PER_PARTITION; iii++) {
                producer.send(new ProducerRecord<>(CST_TOPIC_NAME, ppp, "key-" + iii, "value-" + iii));
            }
        }
        producer.flush();

        // Simulated consumers: COMMITTED offsets (lag = 10 - committed offset).
        kafkaSandbox.seekConsumerGroupOffsets(CST_TOPIC_NAME, CST_GROUP_1, Map.of(
                0, 5L, // partition 0 : lag 5
                1, 2L, // partition 1 : lag 8
                2, 0L  // partition 2 : lag 10
        ));

        kafkaSandbox.seekConsumerGroupOffsets(CST_TOPIC_NAME, CST_GROUP_2, Map.of(
                0, 1L, // partition 0 : lag 9
                1, 4L, // partition 1 : lag 6
                2, 6L  // partition 2 : lag 4
        ));

        try (ConsumerGroupMonitor consumerGroupMonitor = kafkaSandbox.getConsumerGroupMonitor()) {
            consumerGroupMonitor.setLagThreshold(CST_GROUP_1, 3); // alert if lag > 3 -> partitions 0, 1, 2
            consumerGroupMonitor.setLagThreshold(CST_GROUP_2, 4); // alert if lag > 4 -> partitions 0, 1

            Set<TopicPartition> alertsGroup1 = ConcurrentHashMap.newKeySet();
            Set<TopicPartition> alertsGroup2 = ConcurrentHashMap.newKeySet();
            CopyOnWriteArrayList<LagAlertEvent> allAlerts = new CopyOnWriteArrayList<>();

            consumerGroupMonitor.addLagAlertListener(CST_GROUP_1, event -> {
                logger.info("Group1 alert: {}.", event);
                allAlerts.add(event);
                alertsGroup1.add(event.partition());
            });

            consumerGroupMonitor.addLagAlertListener(CST_GROUP_2, event -> {
                logger.info("Group2 alert: {}.", event);
                allAlerts.add(event);
                alertsGroup2.add(event.partition());
            });

            // Start monitoring every 500ms.
            consumerGroupMonitor.startMonitoring(List.of(CST_GROUP_1, CST_GROUP_2), 500);

            // Only partitions with lag > threshold trigger an alert.
            await().atMost(10, TimeUnit.SECONDS)
                   .until(() -> alertsGroup1.size() == 3 && alertsGroup2.size() == 2);

            // Edge-triggered alerts: a few more polling cycles must NOT repeat them.
            TimeUnit.MILLISECONDS.sleep(1500);
            assertEquals(5, allAlerts.size(), "Each partition above its threshold must be alerted exactly once.");
            assertEquals(Set.of(tp(CST_TOPIC_NAME, 0), tp(CST_TOPIC_NAME, 1)), alertsGroup2);

            // Verification of consumer group information (exact, deterministic lags).
            ConsumerGroupInfo info1 = consumerGroupMonitor.getConsumerGroupInfo(CST_GROUP_1);
            ConsumerGroupInfo info2 = consumerGroupMonitor.getConsumerGroupInfo(CST_GROUP_2);

            info1.offsets().forEach((tp, o) -> logger.info("Group1: {} - lag: {}.", tp, o.lag()));
            info2.offsets().forEach((tp, o) -> logger.info("Group2: {} - lag: {}.", tp, o.lag()));

            assertEquals(5L,  info1.offsets().get(tp(CST_TOPIC_NAME, 0)).lag());
            assertEquals(8L,  info1.offsets().get(tp(CST_TOPIC_NAME, 1)).lag());
            assertEquals(10L, info1.offsets().get(tp(CST_TOPIC_NAME, 2)).lag());
            assertEquals(9L,  info2.offsets().get(tp(CST_TOPIC_NAME, 0)).lag());
            assertEquals(6L,  info2.offsets().get(tp(CST_TOPIC_NAME, 1)).lag());
            assertEquals(4L,  info2.offsets().get(tp(CST_TOPIC_NAME, 2)).lag());
        }
    }

    private static TopicPartition tp(String topic, int partition) {
        return new TopicPartition(topic, partition);
    }
}
