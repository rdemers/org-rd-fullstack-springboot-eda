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
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link BrokerLifecycle} implementation that connects to an already-running
 * external Kafka cluster (local Docker Compose, Confluent Cloud, Amazon MSK, …).
 * <p>
 * On {@link #start}, the lifecycle:
 * <ol>
 *   <li>Opens a long-lived {@link AdminClient} for the provided bootstrap-servers.</li>
 *   <li>Performs a fast {@code describeCluster} call to verify connectivity and fail
 *       early if the cluster is unreachable.</li>
 *   <li>Synchronises every topic in the registry:
 *       <ul>
 *         <li>If the topic exists — nothing to do.</li>
 *         <li>If the topic does not exist and {@code autoCreateTopic = true} — creates it.</li>
 *         <li>If the topic does not exist and {@code autoCreateTopic = false} — throws
 *             {@link IllegalStateException}.</li>
 *       </ul>
 *   </li>
 * </ol>
 * The same {@link AdminClient} remains open until {@link #stop()} so that topics
 * added after start (e.g. the default-DLT) can also be synchronised on demand.
 * <p>
 * <b>Security:</b> managed clusters require client properties such as
 * {@code security.protocol}, {@code sasl.mechanism} or {@code sasl.jaas.config}.
 * They are given through {@link KafkaSandbox.Builder#clientProperties(Map)} and applied
 * to the AdminClient as well as to every producer and consumer built by the sandbox.
 * Also note that the sandbox defaults (1 replica per topic) are usually rejected by
 * managed clusters: give an explicit replication factor to {@code addTopic(...)}.
 * <p>
 * {@link #getBrokerMetrics()} is <b>not</b> supported and throws
 * {@link UnsupportedOperationException} (inherited from the interface default).
 * <p>
 * Package-private: not part of the public API of this library.
 */
class ExternalBrokerLifecycle implements BrokerLifecycle {

    private static final Logger logger =
            LoggerFactory.getLogger(ExternalBrokerLifecycle.class);

    private final String              bootstrapServers;
    private final boolean             autoCreateTopic;
    private final Map<String, Object> clientProperties;

    // volatile: read without lock (isStarted, getAdminClient) from other threads.
    private volatile AdminClient adminClient;

    ExternalBrokerLifecycle(String bootstrapServers, boolean autoCreateTopic) {
        this(bootstrapServers, autoCreateTopic, Map.of());
    }

    ExternalBrokerLifecycle(String bootstrapServers, boolean autoCreateTopic, Map<String, Object> clientProperties) {
        if (bootstrapServers == null || bootstrapServers.isBlank())
            throw new IllegalArgumentException("bootstrapServers must not be blank.");

        this.bootstrapServers = bootstrapServers;
        this.autoCreateTopic  = autoCreateTopic;
        this.clientProperties = Map.copyOf(Objects.requireNonNull(clientProperties, "clientProperties must not be null."));
        this.adminClient      = null;
    }

    @Override
    public synchronized void start(KafkaConfig cfg, Map<String, TopicConfig> topicRegistry) {
        if (isStarted())
            return; // Idempotent: never leak the current AdminClient.

        adminClient = createAdminClient();

        // Fail-fast: verify the cluster is reachable before proceeding.
        try {
            String clusterId = adminClient.describeCluster().clusterId()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            logger.debug("ExternalBrokerLifecycle connected to Kafka cluster: {}.", clusterId);
        } catch (Exception ex1) {
            if (ex1 instanceof InterruptedException)
                Thread.currentThread().interrupt();
            closeAdminClient();
            throw new IllegalStateException(
                "Cannot connect to external Kafka cluster at: " + bootstrapServers, ex1);
        }

        try {
            if (!topicRegistry.isEmpty()) {
                topicRegistry.values().forEach(this::syncTopic);
                logger.debug("Topics synchronised with external broker: {}.", topicRegistry.keySet());
            }
        } catch (RuntimeException ex1) {
            closeAdminClient();
            throw ex1;
        }
    }

    @Override
    public synchronized void stop() {
        if (!isStarted())
            return;

        // A closed AdminClient must not keep the lifecycle marked as started. Clearing the
        // reference allows KafkaSandbox.start() to create a fresh client after a stop().
        closeAdminClient();
    }

    @Override
    public String getBootstrapServers() {
        requireStarted();
        return bootstrapServers;
    }

    @Override
    public Set<String> getTopics() throws Exception {
        return getAdminClient().listTopics().names()
            .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void syncTopic(TopicConfig topicConfig) {
        Objects.requireNonNull(topicConfig,"TopicConfig must not be null.");
        BrokerLifecycle.syncTopic(getAdminClient(), topicConfig, autoCreateTopic);
    }

    @Override
    public boolean isStarted()  {
        return (adminClient != null);
    }

    @Override
    public void requireStarted() {
        if (adminClient == null)
            throw new IllegalStateException("ExternalBrokerLifecycle is not started.");
    }

    @Override
    public AdminClient getAdminClient()  {
        AdminClient current = adminClient;
        if (current == null)
            throw new IllegalStateException("ExternalBrokerLifecycle is not started.");
        return current;
    }

    private AdminClient createAdminClient() {
        Properties props = new Properties();
        props.putAll(clientProperties); // Security & co. first; the sandbox settings below win.
        props.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,      bootstrapServers);
        props.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG,     KafkaConstants.CST_REQUEST_TIMEOUT_MS_CONFIG);
        props.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, KafkaConstants.CST_MAX_BLOCK_MS_CONFIG);
        return AdminClient.create(props);
    }

    private void closeAdminClient() {
        try {
            if (adminClient != null)
                adminClient.close(Duration.ofSeconds(KafkaConstants.CST_ADMIN_CLOSE_TIMEOUT_SECONDS));
        } catch (Exception ex) {
            logger.warn("Exception closing ExternalBrokerLifecycle AdminClient:", ex);
        } finally {
            adminClient = null;
        }
    }
}
