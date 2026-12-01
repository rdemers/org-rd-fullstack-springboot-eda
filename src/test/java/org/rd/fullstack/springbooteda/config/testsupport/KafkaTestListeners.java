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
package org.rd.fullstack.springbooteda.config.testsupport;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.ShareAcknowledgment;
import org.springframework.stereotype.Component;

/**
 * {@code @KafkaListener} beans used by the annotation-based Kafka tests (T2100, T2600, T2800).
 *
 * <p><b>Why a top-level component (test sources only)?</b> It lives under the
 * {@code config} package, so it is picked up by the component scan of {@code Application}
 * in EVERY test context. All the {@code @SpringBootTest(classes = Application.class)} classes
 * therefore keep sharing ONE cached Spring context (one embedded broker, one Flink sandbox).
 * A test-specific {@code @Import}/{@code @TestConfiguration} would change the context cache
 * key and start a second context (a second broker, a second set of listeners).</p>
 *
 * <p>It also replaces the {@code @KafkaListener} methods declared directly on test classes:
 * they only worked because Spring post-processes test instances, and with the default
 * PER_METHOD lifecycle each test method registered a new, never-removed container.</p>
 *
 * <p>All listeners are {@code autoStartup = "false"}: each test starts its container
 * (KafkaListenerEndpointRegistry) once its topic exists.</p>
 */
@Component
public class KafkaTestListeners {

    private static final Logger logger = LoggerFactory.getLogger(KafkaTestListeners.class);

    // T2100 - classic and share listeners.
    public static final String T2100_TOPIC_1    = "T2100-topic-1";
    public static final String T2100_GROUP_1    = "T2100-group-1";
    public static final String T2100_LISTENER_1 = "T2100-group-1-listener";

    public static final String T2100_TOPIC_2    = "T2100-topic-2";
    public static final String T2100_GROUP_2    = "T2100-group-2";
    public static final String T2100_LISTENER_2 = "T2100-group-2-listener";

    // T2600 - DLT of the first topic.
    public static final String T2600_TOPIC_DLT_1    = "T2600-topic-1-dlt";
    public static final String T2600_GROUP_DLT_1    = "T2600-dlt-group-1";
    public static final String T2600_LISTENER_DLT_1 = "T2600-dlt-1-listener";

    // T2800 - replay.
    public static final String T2800_TOPIC_REPLAY    = "T2800-replay-topic";
    public static final String T2800_GROUP_REPLAY    = "T2800-replay-group";
    public static final String T2800_LISTENER_REPLAY = "T2800-replay-listener";

    private final AtomicBoolean t2100Success      = new AtomicBoolean(false);
    private final AtomicInteger t2100ShareCount   = new AtomicInteger(0);
    private final AtomicInteger t2600DltCount     = new AtomicInteger(0);
    private final AtomicInteger t2800ReplayCount  = new AtomicInteger(0);

    public AtomicBoolean t2100Success()     { return t2100Success; }
    public AtomicInteger t2100ShareCount()  { return t2100ShareCount; }
    public AtomicInteger t2600DltCount()    { return t2600DltCount; }
    public AtomicInteger t2800ReplayCount() { return t2800ReplayCount; }

    public void resetT2100() {
        t2100Success.set(false);
        t2100ShareCount.set(0);
    }

    // ----------------------------------------------------------------------------------------
    // T2100
    // ----------------------------------------------------------------------------------------

    @KafkaListener(id = T2100_LISTENER_1, topics = T2100_TOPIC_1, groupId = T2100_GROUP_1,
                   containerFactory = "kafkaListenerContainerFactory", autoStartup = "false")
    public void listenClassic(ConsumerRecord<String, String> record, Acknowledgment ack) {
        logger.info("T2100 - Received message: {}", record.value());
        ack.acknowledge();
        t2100Success.set(true);
    }

    @KafkaListener(id = T2100_LISTENER_2, topics = T2100_TOPIC_2, groupId = T2100_GROUP_2,
                   containerFactory = "shareKafkaListenerContainerFactory", autoStartup = "false")
    public void listenShared(ConsumerRecord<String, String> record, ShareAcknowledgment ack) {

        logger.info("T2100 - Received shared message at offset {}", record.offset());
        t2100ShareCount.incrementAndGet();
        String value = record.value();

        if (value.startsWith("ACK")) {
            logger.info("ACK - offset={}", record.offset());
            ack.acknowledge(); // Acknowledge the message, no further delivery.
        } else if (value.startsWith("RELEASE")) {
            logger.warn("NACK / RETRY - offset={}", record.offset());
            ack.release(); // Release the message, it will be redelivered to the same
                           // or another consumer in the group (up to the delivery count limit).
        } else if (value.startsWith("REJECT")) {
            logger.error("FINAL - offset={}", record.offset());
            ack.reject(); // Reject the message: it is ARCHIVED by Kafka (never redelivered).
                          // Share groups have NO built-in DLT: to keep a copy, publish it first
                          // (see KafkaSandbox.publishToDlt() and T2200).
        } else if (value.startsWith("RENEW")) {
            logger.info("RENEW - offset={}", record.offset());
            ack.renew(); // Extends the acquisition lock: the record stays "in flight" for this
                         // consumer. It is NOT a final acknowledgement: without a later
                         // acknowledge/release/reject, the lock expires and it is redelivered.
        } else {
            logger.error("Unexpected message - offset={}", record.offset());
            ack.reject(); // Permanent rejection (archived), see REJECT above.
        }
    }

    // ----------------------------------------------------------------------------------------
    // T2600
    // ----------------------------------------------------------------------------------------

    @KafkaListener(id = T2600_LISTENER_DLT_1, topics = T2600_TOPIC_DLT_1, groupId = T2600_GROUP_DLT_1,
                   containerFactory = "kafkaListenerContainerFactory", autoStartup = "false")
    public void listenT2600Dlt(ConsumerRecord<String, String> record, Acknowledgment ack) {
        logger.info("T2600 - DLT - Received message: {}.", record.value());
        t2600DltCount.incrementAndGet();
        ack.acknowledge();
    }

    // ----------------------------------------------------------------------------------------
    // T2800
    // ----------------------------------------------------------------------------------------

    @KafkaListener(id = T2800_LISTENER_REPLAY, topics = T2800_TOPIC_REPLAY, groupId = T2800_GROUP_REPLAY,
                   containerFactory = "kafkaListenerContainerFactory", autoStartup = "false")
    public void listenT2800Replay(ConsumerRecord<String, String> record, Acknowledgment ack) {
        logger.info("T2800 - Received replay message: {}.", record.value());
        ack.acknowledge();
        logger.info("T2800 - records count: {}.", t2800ReplayCount.incrementAndGet());
    }
}
