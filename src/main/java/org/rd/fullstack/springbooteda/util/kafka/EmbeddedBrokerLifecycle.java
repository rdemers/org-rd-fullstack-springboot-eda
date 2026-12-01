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

import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;

import kafka.server.BrokerServer;

/**
 * {@link BrokerLifecycle} implementation backed by a Spring-Kafka
 * {@link EmbeddedKafkaKraftBroker} (in-process, KRaft mode).
 * <p>
 * This is the default implementation used when no external bootstrap-servers
 * URL is provided to {@link KafkaSandbox.Builder}.  It is ideal for local
 * development and integration tests because no external Kafka infrastructure
 * is required.
 * <p>
 * <b>Not for production data:</b> single broker, replication factor 1, data stored
 * in a temporary directory and lost at each restart.
 * <p>
 * Topics are listed and created through the {@link AdminClient} (LIVE broker metadata),
 * not through the in-memory topic set of {@code EmbeddedKafkaKraftBroker}, so that topics
 * created by another client (external sandbox, Flink, auto-creation, ...) are seen.
 * <p>
 * <b>Note on internal API usage:</b> {@link #getBrokerMetrics()} relies on
 * the Kafka internal class {@code kafka.server.BrokerServer}.  This API is
 * not guaranteed to be stable across Kafka versions.
 * <p>
 * Package-private: not part of the public API of this library.
 */
class EmbeddedBrokerLifecycle implements BrokerLifecycle {

    private static final Logger logger =
            LoggerFactory.getLogger(EmbeddedBrokerLifecycle.class);

    // volatile: read without lock (isStarted, getBootstrapServers) from listener threads.
    private volatile EmbeddedKafkaKraftBroker broker;
    private volatile AdminClient              adminClient;

    public EmbeddedBrokerLifecycle() {
        super();
        broker = null;
        adminClient = null;
    }

    @Override
    public synchronized void start(KafkaConfig cfg, Map<String, TopicConfig> topicRegistry) {
        if (isStarted())
            return;

        // Note: the first argument is the number of BROKERS (cfg.clusters()); the second one is the
        // default partition count of the topics given to the EmbeddedKafkaKraftBroker constructor
        // (none here). Topics added through KafkaSandbox.addTopic() use their own partition count.
        EmbeddedKafkaKraftBroker newBroker =
                new EmbeddedKafkaKraftBroker(cfg.clusters(), cfg.clusterPartitions());

        newBroker.brokerProperties(buildBrokerProperties(cfg));
        newBroker.afterPropertiesSet();
        this.broker = newBroker;

        try {
            if (!topicRegistry.isEmpty()) {
                topicRegistry.values().forEach(this::syncTopic);
                logger.debug("Topics created on embedded broker: {}.", topicRegistry.keySet());
            }
        } catch (RuntimeException ex) {
            // Rollback: do not leave a started broker with a partial set of topics.
            stop();
            throw ex;
        }
    }

    @Override
    public synchronized void stop() {
        if (!isStarted())
            return;

        // Close the AdminClient first, while the broker is still reachable.
        try {
            if (adminClient != null)
                adminClient.close(Duration.ofSeconds(KafkaConstants.CST_ADMIN_CLOSE_TIMEOUT_SECONDS));
        } catch (Exception ex) {
            logger.warn("Exception closing embedded AdminClient:", ex);
        }

        try {
            broker.destroy();
        } catch (Exception ex) {
            logger.warn("Exception destroying embedded Kafka broker:", ex);
        } finally {
            broker = null;
            adminClient = null;
        }
    }

    @Override
    public String getBootstrapServers() {
        EmbeddedKafkaKraftBroker current = broker;
        if (current == null)
            throw new IllegalStateException("EmbeddedBrokerLifecycle is not started.");
        return current.getBrokersAsString();
    }

    @Override
    public Set<String> getTopics() throws Exception {
        requireStarted();
        return getAdminClient().listTopics().names()
            .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void syncTopic(TopicConfig topicConfig) {
        requireStarted();
        Objects.requireNonNull(topicConfig, "TopicConfig must not be null.");

        // The embedded broker is a sandbox: missing topics are always created.
        BrokerLifecycle.syncTopic(getAdminClient(), topicConfig, true);
    }

    @Override
    public Map<MetricName, ? extends Metric> getBrokerMetrics() {
        requireStarted();
        Map<Integer, BrokerServer> brokers = broker.getCluster().brokers();
        if (brokers.isEmpty())
            return Collections.emptyMap();

        return brokers.values().iterator().next().metrics().metrics();
    }

    @Override
    public boolean isStarted() {
        return broker != null;
    }

    @Override
    public void requireStarted() {
        if (broker == null)
            throw new IllegalStateException("EmbeddedBrokerLifecycle is not started.");
    }

    @Override
    public synchronized AdminClient getAdminClient()  {
        requireStarted();

        if (adminClient != null)
            return adminClient;

        Properties props = new Properties();
        props.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,      getBootstrapServers());
        props.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG,     KafkaConstants.CST_REQUEST_TIMEOUT_MS_CONFIG);
        props.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, KafkaConstants.CST_MAX_BLOCK_MS_CONFIG);
        this.adminClient = AdminClient.create(props);

        return adminClient;
    }

    private Map<String, String> buildBrokerProperties(KafkaConfig cfg) {
        return Map.ofEntries(
            // Obsolete -- Map.entry("group.coordinator.rebalance.protocols",            "classic,consumer,share"),
            Map.entry("group.initial.rebalance.delay.ms",                 "0"),
            Map.entry("auto.create.topics.enable",                        String.valueOf(cfg.autoCreateTopic())),
            Map.entry("offsets.topic.replication.factor",                 "1"),
            Map.entry("log.retention.hours",                              String.valueOf(KafkaConstants.CST_EMBEDDED_LOG_RETENTION_HOURS)),
            Map.entry("transaction.state.log.replication.factor",         "1"),
            Map.entry("transaction.state.log.min.isr",                    "1"),
            Map.entry("share.coordinator.state.topic.replication.factor", "1"),
            Map.entry("share.coordinator.state.topic.min.isr",            "1"),
            Map.entry("unstable.api.versions.enable",                     "true") //Only if before Kafka 4.2.
        );
    }
}
