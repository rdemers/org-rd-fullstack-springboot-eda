/*
 * TO BE COMPLETED — draft test for doc/todo/DltRecoverySrv.java.
 * Move it to src/test/java/org/rd/fullstack/springbooteda/ together with the service
 * (src/main/java/.../srv/DltRecoverySrv.java). Not compiled by Maven while it stays in doc/.
 *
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeaders;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.dto.EventFooter;
import org.rd.fullstack.springbooteda.dto.EventHeader;
import org.rd.fullstack.springbooteda.dto.EventMessage;
import org.rd.fullstack.springbooteda.srv.DltRecoverySrv;
import org.rd.fullstack.springbooteda.srv.DltRecoverySrv.ReplayResult;
import org.rd.fullstack.springbooteda.util.JsonMapper;
import org.rd.fullstack.springbooteda.util.kafka.KafkaConstants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.support.KafkaHeaders;

@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("DLT recovery: replay one dead-letter record to its original topic.")
public class T2610_DltRecovery_UT_Tests {

    private static final String CST_TOPIC     = "T2610-topic";
    private static final String CST_TOPIC_DLT = "T2610-topic-dlt";
    private static final String CST_UNKNOWN   = "T2610-unknown-topic";
    private static final int    CST_PARTITION = 0;
    private static final Duration CST_TIMEOUT = Duration.ofSeconds(15);

    @Autowired
    private KafkaSandbox kafkaSandbox;

    private DltRecoverySrv dltRecoverySrv;

    @BeforeEach
    public void setUp() {
        assertTrue(kafkaSandbox.isStarted());
        if (!kafkaSandbox.getTopicRegistry().containsKey(CST_TOPIC))
            kafkaSandbox.addTopic(CST_TOPIC, CST_TOPIC_DLT, 1, (short) 1);
        dltRecoverySrv = new DltRecoverySrv(kafkaSandbox);
    }

    @Test
    @Order(1)
    public void replayRepublishesValueKeyAndBusinessHeaders() throws Exception {
        String value = eventMessage("T2610-event-1");
        RecordMetadata dlt = publishToDlt("key-1", value, CST_TOPIC, "business-value");

        ReplayResult result = dltRecoverySrv.replayDlt(CST_TOPIC_DLT, dlt.partition(), dlt.offset());

        assertEquals("T2610-event-1", result.eventId());
        assertEquals(CST_TOPIC_DLT,   result.dltTopic());
        assertEquals(dlt.offset(),    result.dltOffset());
        assertEquals(CST_TOPIC,       result.originalTopic());

        ConsumerRecord<String, String> replayed = read(CST_TOPIC, result.publishedPartition(), result.publishedOffset());
        assertEquals("key-1", replayed.key());
        assertEquals(value,   replayed.value());
        assertEquals("business-value", header(replayed, "x-business"));
        assertEquals(CST_TOPIC_DLT, header(replayed, DltRecoverySrv.HDR_REPLAY_SOURCE_TOPIC));
        assertEquals(Long.toString(dlt.offset()), header(replayed, DltRecoverySrv.HDR_REPLAY_SOURCE_OFFSET));
        assertNotNull(header(replayed, DltRecoverySrv.HDR_REPLAY_AT));
        for (Header h : replayed.headers())
            assertTrue(!h.key().startsWith("kafka_dlt-"), "DLT header leaked: " + h.key());
    }

    @Test
    @Order(2)
    public void replayingTwicePublishesTwiceWithSameEventId() throws Exception {
        // The service is not a deduplicator: consumer idempotency on eventId must absorb this.
        RecordMetadata dlt = publishToDlt("key-2", eventMessage("T2610-event-2"), CST_TOPIC, null);

        ReplayResult first  = dltRecoverySrv.replayDlt(CST_TOPIC_DLT, dlt.partition(), dlt.offset());
        ReplayResult second = dltRecoverySrv.replayDlt(CST_TOPIC_DLT, dlt.partition(), dlt.offset());

        assertEquals(first.eventId(), second.eventId());
        assertTrue(second.publishedOffset() > first.publishedOffset());
    }

    @Test
    @Order(3)
    public void nonEventMessageValueHasNullEventId() throws Exception {
        RecordMetadata dlt = publishToDlt("key-3", "not-json", CST_TOPIC, null);
        assertNull(dltRecoverySrv.replayDlt(CST_TOPIC_DLT, dlt.partition(), dlt.offset()).eventId());
    }

    @Test
    @Order(4)
    public void rejectsInvalidRequests() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> dltRecoverySrv.replayDlt(CST_TOPIC, 0, 0));          // not a DLT
        assertThrows(IllegalArgumentException.class, () -> dltRecoverySrv.replayDlt(CST_TOPIC_DLT, -1, 0));     // bad partition
        assertThrows(IllegalArgumentException.class, () -> dltRecoverySrv.replayDlt(CST_TOPIC_DLT, 0, 1_000_000)); // out of range

        RecordMetadata noHeader = publishToDlt("key-4", "v", null, null);
        assertThrows(IllegalStateException.class,
            () -> dltRecoverySrv.replayDlt(CST_TOPIC_DLT, noHeader.partition(), noHeader.offset()));

        RecordMetadata unknown = publishToDlt("key-5", "v", CST_UNKNOWN, null);
        assertThrows(IllegalArgumentException.class,
            () -> dltRecoverySrv.replayDlt(CST_TOPIC_DLT, unknown.partition(), unknown.offset()));
    }

    // ------------------------------------------------------------------------------------------

    private static String eventMessage(String eventId) {
        return JsonMapper.writeToJson(new EventMessage<>(
            new EventHeader(eventId, "1.0", "T2610-batch", KafkaConstants.CST_NONE), Map.of("n", 1), new EventFooter()));
    }

    /** Simulates what DeadLetterPublishingRecoverer writes: value + kafka_dlt-* headers. */
    private RecordMetadata publishToDlt(String key, String value, String originalTopic, String business) throws Exception {
        RecordHeaders headers = new RecordHeaders();
        if (originalTopic != null)
            headers.add(KafkaHeaders.DLT_ORIGINAL_TOPIC, originalTopic.getBytes(StandardCharsets.UTF_8));
        headers.add(KafkaHeaders.DLT_EXCEPTION_MESSAGE, "simulated".getBytes(StandardCharsets.UTF_8));
        if (business != null)
            headers.add("x-business", business.getBytes(StandardCharsets.UTF_8));

        return kafkaSandbox.<String, String>getKafkaTemplate(CST_TOPIC_DLT, false)
            .send(new ProducerRecord<>(CST_TOPIC_DLT, CST_PARTITION, key, value, headers))
            .get(CST_TIMEOUT.toSeconds(), TimeUnit.SECONDS)
            .getRecordMetadata();
    }

    private ConsumerRecord<String, String> read(String topic, int partition, long offset) {
        Map<String, Object> cfg = new HashMap<>(kafkaSandbox.buildConsumerConfig());
        cfg.remove(ConsumerConfig.GROUP_ID_CONFIG);
        cfg.put(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "classic");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);

        TopicPartition tp = new TopicPartition(topic, partition);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(cfg)) {
            consumer.assign(List.of(tp));
            consumer.seek(tp, offset);
            long deadline = System.nanoTime() + CST_TIMEOUT.toNanos();
            List<ConsumerRecord<String, String>> seen = new ArrayList<>();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> rec : consumer.poll(Duration.ofMillis(250)).records(tp)) {
                    if (rec.offset() == offset)
                        return rec;
                    seen.add(rec);
                }
            }
            throw new AssertionError("Record " + topic + "-" + partition + "@" + offset + " not found; seen " + seen.size());
        }
    }

    private static String header(ConsumerRecord<String, String> rec, String key) {
        Header h = rec.headers().lastHeader(key);
        return (h == null) ? null : new String(h.value(), StandardCharsets.UTF_8);
    }
}
