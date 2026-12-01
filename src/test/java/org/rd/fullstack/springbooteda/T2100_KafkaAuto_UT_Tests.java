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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.config.testsupport.KafkaTestListeners;
import org.rd.fullstack.springbooteda.util.kafka.KafkaConstants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

/**
 * Annotation-based listeners ({@code @KafkaListener}).
 * <p>
 * The listeners themselves are declared in {@link KafkaTestListeners} (a component of the test
 * sources), NOT in an {@code @Import}ed test configuration: an {@code @Import} changes the Spring
 * context cache key and started a SECOND application context (second broker, second Flink, ...).
 */
@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("KAFKA toolbox, annotation, template, listener demo and tests.")
public class T2100_KafkaAuto_UT_Tests {

    private static final Logger logger = LoggerFactory.getLogger(T2100_KafkaAuto_UT_Tests.class);

    @Autowired
    private KafkaSandbox kafkaSandbox;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private KafkaTestListeners listeners;

    @Test
    @Order(1)
    void kafkaSandboxListenerDemoTest() throws Exception {

        assertTrue(kafkaSandbox.isStarted());
        listeners.resetT2100();

        kafkaSandbox.addTopic(KafkaTestListeners.T2100_TOPIC_1, 10, (short) 1);
        startListener(KafkaTestListeners.T2100_LISTENER_1);

        KafkaTemplate<String, String> kafkaTemplate = kafkaSandbox.getKafkaTemplate(KafkaTestListeners.T2100_TOPIC_1);

        // Wait for the send result in the TEST thread: an assertion (fail) inside a
        // whenComplete() callback runs in a producer thread and never fails the test.
        SendResult<String, String> result =
            kafkaTemplate.send(KafkaTestListeners.T2100_TOPIC_1, "Hello Kafka Embedded!").get(10, TimeUnit.SECONDS);

        logger.info("Template - Message sent to topic {}, partition {}, offset {}.",
            result.getRecordMetadata().topic(),
            result.getRecordMetadata().partition(),
            result.getRecordMetadata().offset());

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilTrue(listeners.t2100Success());
    }

    @Test
    @Order(2)
    void kafkaSandboxShareGroupListenerDemoTest() throws Exception {

        assertTrue(kafkaSandbox.isStarted());
        listeners.resetT2100();

        // configure the share group to start from earliest offset (default = latest).
        // This is important for testing, otherwise the listener will not receive any messages if the topic already has messages.
        //
        // Messages sent before initialization: With the default (latest), the share group sets its start offset at the end
        // of the partition when the first consumer connects. Because this state is initialized on the broker only once the
        // consumer is active, any messages published before your listener finishes starting up and joining the group are skipped.
        //
        // The Only 2 Scenarios Where Messages Are Missed (latest)
        // - Initial group creation: When your consumer connects for the first time with a brand-new group.id,
        //   any messages published before that exact moment are skipped.
        // - Adding new partitions to an existing topic: If the topic's partition count is increased later,
        //   the new partition has no prior state for your share group. It will initialize at latest, potentially
        //   missing messages published to that new partition before the consumer begins reading from it.
        kafkaSandbox.addTopic(KafkaTestListeners.T2100_TOPIC_2,
                              KafkaTestListeners.T2100_TOPIC_2 + KafkaConstants.CST_TOPIC_DLT_POSTFIX, 10, (short) 1);
        kafkaSandbox.configureShareGroupOffsetReset(KafkaTestListeners.T2100_GROUP_2);
        startListener(KafkaTestListeners.T2100_LISTENER_2);

        KafkaTemplate<String, String> kafkaTemplate = kafkaSandbox.getKafkaTemplate(KafkaTestListeners.T2100_TOPIC_2);
        for (String payload : new String[] { "ACK:1001", "RELEASE:1002", "REJECT:1003", "RENEW:1004" })
            kafkaTemplate.send(KafkaTestListeners.T2100_TOPIC_2, payload).get(10, TimeUnit.SECONDS);

        // RELEASE is redelivered, so at least 4 deliveries are expected.
        Awaitility.await().atMost(20, TimeUnit.SECONDS).until(() -> listeners.t2100ShareCount().get() >= 4);
    }

    private void startListener(String listenerId) {
        MessageListenerContainer container = listenerRegistry.getListenerContainer(listenerId);
        assertNotNull(container, "Listener container not found: " + listenerId);
        if (!container.isRunning())
            container.start();
    }
}
