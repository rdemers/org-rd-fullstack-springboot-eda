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
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.srv.SmartLifecycleSrv;
import org.rd.fullstack.springbooteda.util.kafka.KafkaConstants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("KAFKA toolbox, producer, consumer demo and tests.")
public class T2200_KafkaManuel_UT_Tests {
    private static final Logger logger = LoggerFactory.getLogger(
        T2200_KafkaManuel_UT_Tests.class
    );

    @Autowired
    private KafkaSandbox kafkaSandbox;

    @Autowired
    private SmartLifecycleSrv smartLifecycleService;

    @Test
    @Order(1)
    public void kafkaSandboxTopicsDemoTest() {
        assertTrue(kafkaSandbox.isStarted());
        final List<String> CST_TOPIC_NAMES = List.of(
            "T2200-topic-1", "T2200-topic-2", "T2200-topic-3", "T2200-topic-4", "T2200-topic-5");

        // Create topics.
        CST_TOPIC_NAMES.forEach(name -> kafkaSandbox.addTopic(name, 10, (short) 1));

        Set<String> topics = kafkaSandbox.getTopics();
        assertNotNull(topics);
        logger.info(topics.toString());
        assertTrue(topics.containsAll(CST_TOPIC_NAMES), "All the created topics must exist on the broker.");
    }

    @Test
    @Order(2)
    public void kafkaSandboxProducerDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T2200-topic-6";

        // Create topics.
        kafkaSandbox.addTopic(CST_TOPIC_NAME, 10, (short) 1);

        Producer<String, String> producer = kafkaSandbox.getProducer(CST_TOPIC_NAME);
        RecordMetadata metadata = producer.send(
            new ProducerRecord<>(
                CST_TOPIC_NAME,
                "key1",
                "Hello Kafka Embedded!"
            )
        ).get(10, TimeUnit.SECONDS);

        logger.info(
            "Producer - Message sent to topic {}, partition {}, offset {}.",
            metadata.topic(),
            metadata.partition(),
            metadata.offset()
        );
        assertTrue(metadata.offset() >= 0);
    }

    @Test
    @Order(3)
    public void kafkaSandboxTemplateDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T2200-topic-7";

        // Create topics.
        kafkaSandbox.addTopic(CST_TOPIC_NAME, 10, (short) 1);

        KafkaTemplate<String, String> template =
            kafkaSandbox.getKafkaTemplate(CST_TOPIC_NAME);

        // Wait for the result in the TEST thread: a fail() inside whenComplete() runs in a
        // producer thread (the error is swallowed) and the test could even end before the send.
        SendResult<String, String> result =
            template.send(CST_TOPIC_NAME, "key1", "Hello Kafka Embedded!").get(10, TimeUnit.SECONDS);

        logger.info(
            "Message sent to topic {}, partition {}, offset {}.",
            result.getRecordMetadata().topic(),
            result.getRecordMetadata().partition(),
            result.getRecordMetadata().offset()
        );
        assertTrue(result.getRecordMetadata().offset() >= 0);
    }

    @Test
    @Order(4)
    public void kafkaSandboxMessageListenerDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T2200-topic-8";

        // Create a topic.
        kafkaSandbox.addTopic(CST_TOPIC_NAME, 10, (short) 1);

        AtomicBoolean bSuccess = new AtomicBoolean(false);
        kafkaSandbox.setupMessageListener(CST_TOPIC_NAME, (record, ack) -> {

            // Shutting down: NACK so the record is redelivered (a bare return would skip it).
            if (!smartLifecycleService.isRunning()) {
                ack.nack(Duration.ofMillis(KafkaConstants.CST_POLL_DURATION));
                return;
            }

            logger.info("T2200 - Received message: {}.", record.value());
            ack.acknowledge();
            bSuccess.set(true);
        });

        try {
            kafkaSandbox
                .getProducer(CST_TOPIC_NAME)
                .send(new ProducerRecord<>(CST_TOPIC_NAME, "key1", "Hello Kafka!"))
                .get(10, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(10)).untilTrue(bSuccess);
        } finally {
            kafkaSandbox.removeMessageListener(CST_TOPIC_NAME);
        }
    }

    @Test
    @Order(5)
    public void kafkaSandboxContainerListenerDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T2200-topic-9";

        // Create topics.
        kafkaSandbox.addTopic(CST_TOPIC_NAME, 10, (short) 1);

        AtomicBoolean bSuccess = new AtomicBoolean(false);
        kafkaSandbox.setupMessageListener(CST_TOPIC_NAME, (record, ack) -> {

            // Shutting down: NACK so the record is redelivered (a bare return would skip it).
            if (!smartLifecycleService.isRunning()) {
                ack.nack(Duration.ofMillis(KafkaConstants.CST_POLL_DURATION));
                return;
            }

            logger.info("T2200 - Received message: {}.", record.value());
            ack.acknowledge();
            bSuccess.set(true);
        });

        try {
            kafkaSandbox
                .getKafkaTemplate(CST_TOPIC_NAME)
                .send(CST_TOPIC_NAME, "key1", "Hello Container Listener!")
                .get(10, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(10)).untilTrue(bSuccess);
        } finally {
            kafkaSandbox.removeMessageListener(CST_TOPIC_NAME);
        }
    }

    @Test
    @Order(6)
    public void kafkaSandboxShareContainerListenerDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());
        final String CST_TOPIC_NAME = "T2200-topic-10";
        final String CST_GROUP_ID   = "T2200-share-group-10";

        // Create topics.
        kafkaSandbox.addTopic(CST_TOPIC_NAME, CST_TOPIC_NAME + KafkaConstants.CST_TOPIC_DLT_POSTFIX,10, (short) 1);
        kafkaSandbox.configureShareGroupOffsetReset(CST_GROUP_ID);

        AtomicInteger messageCount = new AtomicInteger(0);
        kafkaSandbox.setupShareMessageListener(CST_TOPIC_NAME, CST_GROUP_ID, (record, ack, consumer) -> {

            messageCount.incrementAndGet();
            String value = (String) record.value();

            if (value.startsWith("ACK")) {
                logger.info("T2200 - ACK - offset={}", record.offset());
                ack.acknowledge(); // Acknowledge the message, no further delivery.
            } else if (value.startsWith("RELEASE")) {
                logger.warn("T2200 - NACK / RETRY - offset={}", record.offset());
                ack.release(); // Release the message, it will be redelivered to the same
                               // or another consumer in the group.
            } else if (value.startsWith("REJECT")) {
                logger.error("T2200 - FINAL / DLT - offset={}", record.offset());

                // In `ShareAckMode.MANUAL` mode, the callback handles the acknowledgment itself without
                // throwing an exception to the recoverer: `publishToDlt` must be called before `ack.reject()`
                // (share groups have no built-in DLT, a rejected record is only archived).
                kafkaSandbox.publishToDlt(CST_TOPIC_NAME, record, null);
                ack.reject(); // Reject the message. This is a permanent rejection.
            } else if (value.startsWith("RENEW")) {
                logger.info("T2200 - RENEW - offset={}", record.offset());
                ack.renew(); // Extends the acquisition lock (not a final acknowledgement: without a
                             // later acknowledge/release/reject, the record is redelivered).
            } else { // See previous comment about reject.
                logger.error("T2200 - Unexpected message - offset={}", record.offset());
                kafkaSandbox.publishToDlt(CST_TOPIC_NAME, record, null);
                ack.reject();
            }
        });

        try {
            String[] payloads = { "ACK:1001", "RELEASE:1002", "REJECT:1003", "RENEW:1004" };
            KafkaTemplate<String, String> kafkaTemplate = kafkaSandbox.getKafkaTemplate(CST_TOPIC_NAME);
            for (String payload : payloads) {
                SendResult<String, String> result = kafkaTemplate.send(CST_TOPIC_NAME, payload).get(10, TimeUnit.SECONDS);
                logger.info(
                    "T2200 - Envoyé {} -> partition={}, offset={}",
                    payload,
                    result.getRecordMetadata().partition(),
                    result.getRecordMetadata().offset()
                );
            }

            // Release will be redelivered, so we wait for at least 4 messages to be processed.
            Awaitility.await().atMost(20, TimeUnit.SECONDS).until(() -> messageCount.get() >= 4);
        } finally {
            kafkaSandbox.removeShareMessageListener(CST_TOPIC_NAME, CST_GROUP_ID);
        }
    }
}
