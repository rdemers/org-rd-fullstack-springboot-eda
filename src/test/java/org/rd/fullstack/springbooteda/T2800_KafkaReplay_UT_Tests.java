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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.config.testsupport.KafkaTestListeners;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

/**
 * Demonstrates that a KafkaSandbox configured as a
 * replay engine to fix production bugs.
 */
@SpringBootTest(classes = Application.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("KAFKA sandbox replay from a file — demo and tests.")
public class T2800_KafkaReplay_UT_Tests {

    private static final Logger logger =
        LoggerFactory.getLogger(T2800_KafkaReplay_UT_Tests.class);

    private static final String CST_TOPIC_REPLAY = KafkaTestListeners.T2800_TOPIC_REPLAY;
    private static final String CST_FILE_REPLAY  = "batch-t2800-replay.trx";

    @Autowired
    private KafkaSandbox kafkaSandbox;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private KafkaTestListeners listeners;

    @Test
    @Order(1)
    public void simpleFileReplayTest() throws Exception {

        assertTrue(kafkaSandbox.isStarted());

        kafkaSandbox.addTopic(CST_TOPIC_REPLAY, 10, (short) 1);
        listeners.t2800ReplayCount().set(0);

        // The listener (see KafkaTestListeners) is started once its topic exists.
        MessageListenerContainer container = listenerRegistry.getListenerContainer(KafkaTestListeners.T2800_LISTENER_REPLAY);
        assertNotNull(container);
        if (!container.isRunning())
            container.start();

        KafkaTemplate<String, String> kafkaTemplate = kafkaSandbox.getKafkaTemplate(CST_TOPIC_REPLAY);

        // Read the file as a stream (works from a directory AND from a jar, unlike getFile()).
        List<String> messages;
        try (InputStream in = new ClassPathResource(CST_FILE_REPLAY).getInputStream()) {
            messages = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank())
                .toList();
        }
        assertTrue(!messages.isEmpty(), "The replay file must not be empty.");

        try {
            // Send everything, then wait for every send result in the TEST thread
            // (a fail() inside a whenComplete() callback never fails the test).
            List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>();
            messages.forEach(message -> futures.add(kafkaTemplate.send(CST_TOPIC_REPLAY, message)));
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);

            final int expected = messages.size();
            logger.info("Requests count: {}.", expected);

            // Wait until all messages are processed or timeout (">=" so duplicates fail below, not as a timeout).
            await()
                .atMost(60, TimeUnit.SECONDS)
                .until(() -> listeners.t2800ReplayCount().get() >= expected);

            assertEquals(expected, listeners.t2800ReplayCount().get());
        } finally {
            container.stop();
        }
    }
}
