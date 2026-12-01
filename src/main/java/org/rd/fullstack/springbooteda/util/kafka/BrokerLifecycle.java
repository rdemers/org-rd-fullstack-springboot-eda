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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.errors.TopicExistsException;

/**
 * Strategy interface for Kafka broker lifecycle management.
 * <p>
 * Two implementations are provided:
 * <ul>
 *   <li>{@link EmbeddedBrokerLifecycle} — starts an in-process
 *       {@code EmbeddedKafkaKraftBroker} (default; no external infrastructure).</li>
 *   <li>{@link ExternalBrokerLifecycle} — connects to an already-running
 *       external Kafka cluster (Docker, Confluent Cloud, MSK, …).</li>
 * </ul>
 * The correct implementation is selected automatically by
 * {@link KafkaSandbox.Builder#build()} depending on whether
 * {@link KafkaSandbox.Builder#bootstrapServers(String)} was called.
 * <p>
 * Package-private: not part of the public API of this library.
 */
interface BrokerLifecycle {

    void start(KafkaConfig cfg, Map<String, TopicConfig> topicRegistry);
    void stop();

    String getBootstrapServers();

    boolean isStarted();
    void    requireStarted();

    AdminClient getAdminClient();

    Set<String> getTopics() throws Exception;
    void syncTopic(TopicConfig topicConfig);

    default Map<MetricName, ? extends Metric> getBrokerMetrics() {
        throw new UnsupportedOperationException(
            "getBrokerMetrics() is not supported by this BrokerLifecycle implementation.");
    }

    /**
     * Synchronizes a topic (and its DLT) with the broker, using its LIVE metadata.
     * Missing topics are created only if {@code createMissing} is true, otherwise an
     * {@link IllegalStateException} is thrown. A topic created concurrently by another
     * client ({@link TopicExistsException}) is treated as a success.
     */
    static void syncTopic(AdminClient adminClient, TopicConfig topicConfig, boolean createMissing) {
        try {
            Set<String> existingTopics = adminClient.listTopics().names()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            List<NewTopic> toCreate = new ArrayList<>();
            List<String>   wanted   = new ArrayList<>();
            wanted.add(topicConfig.name());
            if (!topicConfig.dltName().isEmpty())
                wanted.add(topicConfig.dltName());

            for (String topic : wanted) {
                if (existingTopics.contains(topic))
                    continue;
                if (!createMissing)
                    throw new IllegalStateException("Topic '" + topic + "' does not exist on the broker " +
                                                    "and autoCreateTopic is false.");
                toCreate.add(new NewTopic(topic, topicConfig.partitions(), topicConfig.replicas()));
            }

            if (toCreate.isEmpty())
                return;

            for (Map.Entry<String, KafkaFuture<Void>> entry : adminClient.createTopics(toCreate).values().entrySet()) {
                try {
                    entry.getValue().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (ExecutionException ex) {
                    if (!(ex.getCause() instanceof TopicExistsException))
                        throw ex;
                    // Created concurrently by another client: nothing to do.
                }
            }

            // In KRaft, createTopics() completes once the CONTROLLER has committed the topics, but
            // the broker metadata (seen by listTopics/producers/consumers) is updated asynchronously.
            // Wait until the new topics are visible, so that the caller can use them right away.
            awaitTopicsVisible(adminClient, toCreate.stream().map(NewTopic::name).toList());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while synchronising topic '" + topicConfig.name() + "'.", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to synchronise topic '" + topicConfig.name() + "' with the broker.", ex);
        }
    }

    /** Polls the broker metadata until every topic is listed (bounded by CST_ADMIN_TIMEOUT_SECONDS). */
    private static void awaitTopicsVisible(AdminClient adminClient, List<String> topics)
            throws InterruptedException, ExecutionException, TimeoutException {

        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS);
        while (true) {
            Set<String> visible = adminClient.listTopics().names()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (visible.containsAll(topics))
                return;

            if (System.nanoTime() > deadline)
                throw new TimeoutException("Topics not visible in the broker metadata after "
                    + KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS + " s: " + topics);

            Thread.sleep(50);
        }
    }
}
