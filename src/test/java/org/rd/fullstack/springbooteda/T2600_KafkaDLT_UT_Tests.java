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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.config.testsupport.KafkaTestListeners;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;

/**
 * Retry then Dead Letter Topic.
 * <p>
 * Note: the producer is transactional and the consumers read committed records only, but the
 * DLT publication itself is NOT part of a transaction (it is not an exactly-once flow).
 */
@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("KAFKA toolbox, template and DLT in TRX mode demo and tests.")
public class T2600_KafkaDLT_UT_Tests {
    private static final Logger logger = LoggerFactory.getLogger(
        T2600_KafkaDLT_UT_Tests.class
    );

    private static final int CST_NBR_REQUEST_VALID_COUNT = 4;
    private static final int CST_NBR_REQUEST_DLT_COUNT   = 1;

    private static final String CST_TOPIC_NAME_1     = "T2600-topic-1";
    private static final String CST_TOPIC_NAME_DLT_1 = KafkaTestListeners.T2600_TOPIC_DLT_1;

    private static final String CST_TOPIC_NAME_2     = "T2600-topic-2";
    private static final String CST_TOPIC_NAME_DLT_2 = "T2600-topic-2-dlt";

    // One group per (topic, test): sharing a group between unrelated listeners is confusing.
    private static final String CST_TOPIC_GROUP_NRM_1 = "T2600-nrm-group-1";
    private static final String CST_TOPIC_GROUP_NRM_2 = "T2600-nrm-group-2";
    private static final String CST_TOPIC_GROUP_DLT_2 = "T2600-dlt-group-2";

    @Autowired
    private KafkaSandbox kafkaSandbox;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private KafkaTestListeners listeners;

    private AtomicInteger rcvCount;
    private AtomicInteger dltCount;

    @Test
    @Order(1)
    public void kafkaSandboxDltAnnotationListenerDemoTest() {
        assertTrue(kafkaSandbox.isStarted());

        // Create topic.
        kafkaSandbox.addTopic(CST_TOPIC_NAME_1, CST_TOPIC_NAME_DLT_1, 10, (short) 1);

        // DLT consumed by an annotation listener (see KafkaTestListeners).
        listeners.t2600DltCount().set(0);
        MessageListenerContainer dltContainer = listenerRegistry.getListenerContainer(KafkaTestListeners.T2600_LISTENER_DLT_1);
        assertNotNull(dltContainer);
        if (!dltContainer.isRunning())
            dltContainer.start();

        // Get Kafka template.
        KafkaTemplate<String, String> template =
                kafkaSandbox.getKafkaTemplate(CST_TOPIC_NAME_1, true);

        rcvCount = new AtomicInteger(0);

        // Setup message listener.
        kafkaSandbox.setupMessageListener(CST_TOPIC_NAME_1, CST_TOPIC_GROUP_NRM_1, (record, ack) -> {

            if (record.key() instanceof String keyStr) {
                if ("key2".equals(keyStr)) {
                    logger.info("DLT Simulation ...");
                    throw new IllegalStateException("A simulated exception was generated for the message: " + record.value());
                }
            }

            logger.info("NRM - Received message: {}.", record.value());
            ack.acknowledge();
            rcvCount.incrementAndGet();
        });

        try {
            // Send messages in a transaction.
            sendFiveMessages(template, CST_TOPIC_NAME_1);

            // Wait until all messages are processed or timeout.
            await()
                .atMost(30, TimeUnit.SECONDS)
                .until(() -> ((rcvCount.get() >= CST_NBR_REQUEST_VALID_COUNT) &&
                              (listeners.t2600DltCount().get() >= CST_NBR_REQUEST_DLT_COUNT)));

            // Assert all requests processed.
            assertEquals(CST_NBR_REQUEST_VALID_COUNT, rcvCount.get());
            assertEquals(CST_NBR_REQUEST_DLT_COUNT, listeners.t2600DltCount().get());
        } finally {
            kafkaSandbox.removeMessageListener(CST_TOPIC_NAME_1, CST_TOPIC_GROUP_NRM_1);
            dltContainer.stop();
        }
    }

    @Test
    @Order(2)
    public void kafkaSandboxDltMessageListenerDemoTest() {
        assertTrue(kafkaSandbox.isStarted());

        // Create topic.
        kafkaSandbox.addTopic(CST_TOPIC_NAME_2, CST_TOPIC_NAME_DLT_2, 10, (short) 1);

        // Get Kafka template.
        KafkaTemplate<String, String> template =
                kafkaSandbox.getKafkaTemplate(CST_TOPIC_NAME_2, true);

        rcvCount = new AtomicInteger(0);
        dltCount = new AtomicInteger(0);

        // Setup message listener.
        kafkaSandbox.setupMessageListener(CST_TOPIC_NAME_2, CST_TOPIC_GROUP_NRM_2, (record, ack) -> {

            if (record.key() instanceof String keyStr) {
                if ("key2".equals(keyStr)) {
                    logger.info("DLT Simulation ...");
                    throw new IllegalStateException("A simulated exception was generated for the message: " + record.value());
                }
            }

            logger.info("NRM - Received message: {}.", record.value());
            ack.acknowledge();
            rcvCount.incrementAndGet();
        });

        // Setup message listener - DLT.
        kafkaSandbox.setupMessageListener(CST_TOPIC_NAME_DLT_2, CST_TOPIC_GROUP_DLT_2, (record, ack) -> {
            logger.info("DLT - Received message: {}.", record.value());
            dltCount.incrementAndGet();
            ack.acknowledge();
        });

        try {
            // Send messages in a transaction.
            sendFiveMessages(template, CST_TOPIC_NAME_2);

            // Wait until all messages are processed or timeout.
            await()
                .atMost(30, TimeUnit.SECONDS)
                .until(() -> ((rcvCount.get() >= CST_NBR_REQUEST_VALID_COUNT) &&
                              (dltCount.get() >= CST_NBR_REQUEST_DLT_COUNT)));

            // Assert all requests processed.
            assertEquals(CST_NBR_REQUEST_VALID_COUNT, rcvCount.get());
            assertEquals(CST_NBR_REQUEST_DLT_COUNT, dltCount.get());
        } finally {
            kafkaSandbox.removeMessageListener(CST_TOPIC_NAME_2, CST_TOPIC_GROUP_NRM_2);
            kafkaSandbox.removeMessageListener(CST_TOPIC_NAME_DLT_2, CST_TOPIC_GROUP_DLT_2);
        }
    }

    private void sendFiveMessages(KafkaTemplate<String, String> template, String topic) {
        template.executeInTransaction(kt -> {
            kt.send(topic, "key1", "message 1");
            kt.send(topic, "key2", "message 2");
            kt.send(topic, "key3", "message 3");
            kt.send(topic, "key4", "message 4");
            kt.send(topic, "key5", "message 5");
            return null;
        });
    }
 }
