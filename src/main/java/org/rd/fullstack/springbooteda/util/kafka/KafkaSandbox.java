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

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.clients.admin.DescribeTopicsResult;
import org.apache.kafka.clients.admin.GroupListing;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsResult;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsSpec;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.RecordsToDelete;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.AcknowledgeType;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.GroupType;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultShareConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.AcknowledgingMessageListener;
import org.springframework.kafka.listener.AcknowledgingShareConsumerAwareMessageListener;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ShareKafkaMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.ContainerProperties.AckMode;
import org.springframework.kafka.listener.ContainerProperties.ShareAckMode;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.GenericMessageListener;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.kafka.listener.ShareConsumerRecordRecoverer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.backoff.FixedBackOff;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Kafka sandbox: an embedded (or external) broker plus cached producers, templates,
 * consumers and listener containers, for demos and integration tests.
 * <p>
 * <b>Thread-safety of the objects handed out:</b>
 * <ul>
 *   <li>{@link KafkaTemplate} (transactional or not) — safe to share between threads.</li>
 *   <li>{@link Producer} from {@link #getProducer(String, boolean)} — cached and shared. A
 *       non-transactional producer is thread-safe; a <b>transactional</b> one is NOT (two
 *       threads must not run a transaction on it at the same time). Use
 *       {@link #createProducer(String, boolean)} to get a dedicated instance.</li>
 *   <li>{@link KafkaConsumer} from {@link #getConsumer(String, String)} — cached and shared,
 *       and {@code KafkaConsumer} is NOT thread-safe: use it from a single thread. Use
 *       {@link #createConsumer(String, String)} to get a dedicated instance (the caller closes it).</li>
 * </ul>
 * <b>Not for production data</b> when the embedded broker is used (single broker, RF 1,
 * temporary storage lost at each restart).
 */
public class KafkaSandbox extends AbstractTopicHandler<KafkaSandbox> implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(KafkaSandbox.class);

    // To be completed ... Next release. See DLT setup.
    //private static final EnumSet<AckMode> TRANSACTIONAL_ACK_MODES =
    // EnumSet.of(AckMode.MANUAL_IMMEDIATE, AckMode.MANUAL);

    // Strategy: selects embedded or external broker at build() time.
    private final KafkaConfig         cfg;
    private final BrokerLifecycle     brokerLifecycle;
    private final Map<String, Object> clientProperties; // Extra client props (security, ...), may be empty.

    // Note: Caches grow unbounded throughout the lifetime of this sandbox instance.
    //       This should not be an issue, as cached items remain in memory
    //       for the lifetime of the process.
    //       During shutdown, ensure that all resources are properly released.
    //
    // Locking: every cache is guarded by "this", except producerCache and templateCache which are
    //          concurrent maps read WITHOUT the lock (fast path). This keeps listener threads that
    //          publish to a DLT from blocking on the sandbox monitor (e.g. while stop() is running).
    private final Map<ErrorHandleCacheKey, DefaultErrorHandler>          errorHandlerCache;
    private final Map<ErrorHandleCacheKey, ShareConsumerRecordRecoverer> consumerRecordRecovererCache;

    private final Map<ProducerCacheKey, Producer<?, ?>>                           producerCache;
    private final Map<TemplateCacheKey, KafkaTemplate<?, ?>>                      templateCache;
    private final Map<ConsumerCacheKey, KafkaConsumer<?, ?>>                      consumerCache;
    private final Map<ListenerCacheKey, ConcurrentMessageListenerContainer<?, ?>> listenerCache;
    private final Map<ListenerCacheKey, ShareKafkaMessageListenerContainer<?, ?>> shareListenerCache;

    // Concurrent set: monitors unregister themselves (ConsumerGroupMonitor.close()), possibly
    // while stop() is releasing them.
    private final Set<ConsumerGroupMonitor> monitorRegistry;

    private record ErrorHandleCacheKey(String topicName) {}
    private record ProducerCacheKey(String topicName, String suffix) {}
    private record TemplateCacheKey(String topicName, String suffix) {}
    private record ConsumerCacheKey(String groupId, String topicName) {}
    private record ListenerCacheKey(String groupId, String topicName) {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder extends AbstractTopicHandler<Builder> {

        private int clusters          = KafkaConstants.CST_NBR_CLUSTERS_DEFAULT;
        private int clusterPartitions = KafkaConstants.CST_NBR_CLUSTERS_PARTITIONS_DEFAULT;
        private int concurrency       = KafkaConstants.CST_NBR_CONCURRENCY_DEFAULT;

        private boolean             autoCreateTopic          = false;
        private boolean             autoStart                = false;
        private String              externalBootstrapServers = null; // null → use embedded broker.
        private Map<String, Object> clientProperties         = Map.of();

        /**
         * Number of embedded BROKERS (despite its name, not a number of clusters).
         *
         * @deprecated Due to a bug in the current version of EmbeddedKafkaKraftBroker, only a single
         * broker is supported. This method is a no-op and will be re-enabled in a future release.
         */
        @Deprecated
        public Builder clusters(int clusters) {
            if (clusters != 1) {
                logger.warn("Due to an existing bug, only 1 cluster is supported. Ignoring the value {}.", clusters);
            }
            // Do nothing, as it's forced to 1.
            return this;
        }

        /**
         * Default partition count of the topics created by the embedded broker ITSELF
         * (constructor topics / broker-side auto-creation). Topics registered through
         * {@code addTopic(...)} always use their own partition count. Ignored for external brokers.
         */
        public Builder clusterPartitions(int clusterPartitions) {
            this.clusterPartitions = clusterPartitions;
            return this;
        }

        public Builder concurrency(int concurrency) {
            this.concurrency = concurrency;
            return this;
        }

        public Builder autoStart(boolean autoStart) {
            this.autoStart = autoStart;
            return this;
        }

        public Builder autoCreateTopic(boolean autoCreateTopic) {
            this.autoCreateTopic = autoCreateTopic;
            return this;
        }

        /**
         * Connects to an external Kafka cluster instead of starting an embedded broker.
         * <p>
         * When this is set, {@link EmbeddedBrokerLifecycle} is replaced by
         * {@link ExternalBrokerLifecycle}.  The {@code clusterPartitions} parameter
         * is ignored for external brokers.
         *
         * @param url bootstrap-servers string, e.g. {@code "kafka-host:9092"}
         */
        public Builder bootstrapServers(String url) {
            Objects.requireNonNull(url, "bootstrapServers must not be null.");
            this.externalBootstrapServers = url;
            return this;
        }

        /**
         * Extra client properties applied to the AdminClient (external broker) and to every
         * producer and consumer built by the sandbox, typically the security settings of a
         * managed cluster ({@code security.protocol}, {@code sasl.mechanism},
         * {@code sasl.jaas.config}, ...). They never override a property set by the sandbox
         * itself or by a topic ({@code extraProducerProps}/{@code extraConsumerProps}).
         */
        public Builder clientProperties(Map<String, Object> clientProperties) {
            Objects.requireNonNull(clientProperties, "clientProperties must not be null.");
            this.clientProperties = Map.copyOf(clientProperties);
            return this;
        }

        public KafkaSandbox build() {
            KafkaConfig cfg = new KafkaConfig(
                UUID.randomUUID(), clusters, clusterPartitions, concurrency, autoCreateTopic
            );

            BrokerLifecycle lifecycle = (externalBootstrapServers != null)
                ? new ExternalBrokerLifecycle(externalBootstrapServers, autoCreateTopic, clientProperties)
                : new EmbeddedBrokerLifecycle();

            KafkaSandbox kafkaSandbox = new KafkaSandbox(cfg, lifecycle, getTopicRegistry(), clientProperties);
            if (autoStart)
                kafkaSandbox.start();

            return kafkaSandbox;
        }

        @Override
        public void preProcess(TopicConfig topicConfig) { /* Nothing to do in the builder. */ }

        @Override
        public void postProcess(TopicConfig topicConfig) { /* Nothing to do in the builder. */ }
    }

    private KafkaSandbox(KafkaConfig cfg, BrokerLifecycle brokerLifecycle,
                         Map<String, TopicConfig> topicRegistry, Map<String, Object> clientProperties) {
        super(topicRegistry);
        this.cfg              = Objects.requireNonNull(cfg, "KafkaConfig must not be null.");
        this.brokerLifecycle  = Objects.requireNonNull(brokerLifecycle, "BrokerLifecycle must not be null.");
        this.clientProperties = Map.copyOf(Objects.requireNonNull(clientProperties, "clientProperties must not be null."));

        this.errorHandlerCache            = new HashMap<>();
        this.consumerRecordRecovererCache = new HashMap<>();

        this.producerCache      = new ConcurrentHashMap<>();
        this.templateCache      = new ConcurrentHashMap<>();
        this.consumerCache      = new HashMap<>();
        this.listenerCache      = new HashMap<>();
        this.shareListenerCache = new HashMap<>();
        this.monitorRegistry    = ConcurrentHashMap.newKeySet();
    }

    public synchronized void start() {
        if (brokerLifecycle.isStarted())
            return;

        brokerLifecycle.start(cfg, getTopicRegistry());
        logger.debug("KafkaSandbox started on: {}.", brokerLifecycle.getBootstrapServers());
    }

    public synchronized void stop() {
        if (!brokerLifecycle.isStarted())
            return;

        // Iterate over COPIES: closing a monitor unregisters it from monitorRegistry.
        // Listeners are stopped before the templates/producers they may use (DLT).
        List.copyOf(monitorRegistry).forEach(m -> close(m));
        List.copyOf(listenerCache.values()).forEach(c -> close(c));
        List.copyOf(shareListenerCache.values()).forEach(c -> close(c));
        List.copyOf(consumerCache.values()).forEach(c -> close(c));
        List.copyOf(templateCache.values()).forEach(t -> close(t));
        List.copyOf(producerCache.values()).forEach(p -> close(p));

        errorHandlerCache.clear();
        consumerRecordRecovererCache.clear();

        monitorRegistry.clear();
        consumerCache.clear();
        listenerCache.clear();
        shareListenerCache.clear();
        templateCache.clear();
        producerCache.clear();

        brokerLifecycle.stop();
        logger.debug("KafkaSandbox stopped and all resources released.");
    }

    @Override
    public void close() {
        stop();
    }

    public <K, V> Producer<K, V> getProducer(String topicName) {
        return getProducer(topicName, false);
    }

    /**
     * Returns the CACHED producer of a topic (one non-transactional and one transactional per topic).
     * A transactional producer must not be used by two threads at the same time: see
     * {@link #createProducer(String, boolean)}.
     */
    @SuppressWarnings("unchecked")
    public <K, V> Producer<K, V> getProducer(String topicName, boolean indTrxFlag) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final ProducerCacheKey key =
            new ProducerCacheKey(topicName,
                (indTrxFlag ? KafkaConstants.CST_TRX_TRX_POSTFIX : KafkaConstants.CST_TRX_NO_TRX_POSTFIX));

        // Fast path: return the cached producer without acquiring the sandbox monitor.
        Producer<?, ?> cached = producerCache.get(key);
        if (cached != null)
            return (Producer<K, V>) cached;

        synchronized (this) {
            brokerLifecycle.requireStarted();
            cached = producerCache.get(key);
            if (cached != null)
                return (Producer<K, V>) cached;

            Producer<K, V> created = createProducer(topicName, indTrxFlag);
            producerCache.put(key, created);
            return created;
        }
    }

    /**
     * Creates a NEW, non-cached producer for a topic. The caller owns it and must close it.
     * A transactional producer gets a unique {@code transactional.id} and is already initialized.
     * <p>
     * Note: the transactional id is random, so there is no zombie fencing across restarts
     * (atomic writes only); a real exactly-once producer needs a stable id.
     */
    public <K, V> Producer<K, V> createProducer(String topicName, boolean indTrxFlag) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final TopicConfig topicConfig = getTopicConfig(topicName);
        final String bootstrap = brokerLifecycle.getBootstrapServers();
        Map<String, Object> props = indTrxFlag
            ? ConfigProvider.buildTransactionalProducerConfig(bootstrap, topicConfig, getUniqueTrxID())
            : ConfigProvider.buildProducerConfig(bootstrap, topicConfig);

        Producer<K, V> created = new KafkaProducer<>(applyClientProperties(props));
        if (indTrxFlag) {
            try {
                created.initTransactions();
            } catch (RuntimeException ex) {
                created.close(Duration.ZERO);
                throw ex;
            }
        }
        return created;
    }

    public <K, V> KafkaTemplate<K, V> getKafkaTemplate(String topicName) {
        return getKafkaTemplate(topicName, false);
    }

    @SuppressWarnings("unchecked")
    public <K, V> KafkaTemplate<K, V> getKafkaTemplate(String topicName, boolean indTrxFlag) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final TemplateCacheKey key =
            new TemplateCacheKey(topicName,
                (indTrxFlag ? KafkaConstants.CST_TRX_TRX_POSTFIX : KafkaConstants.CST_TRX_NO_TRX_POSTFIX));

        // Fast path: no lock (called from listener threads when publishing to a DLT).
        KafkaTemplate<?, ?> cached = templateCache.get(key);
        if (cached != null)
            return (KafkaTemplate<K, V>) cached;

        synchronized (this) {
            brokerLifecycle.requireStarted();
            cached = templateCache.get(key);
            if (cached != null)
                return (KafkaTemplate<K, V>) cached;

            final TopicConfig topicCfg = getTopicConfig(topicName);
            ProducerFactory<K, V> pf = buildProducerFactory(topicCfg,
                (indTrxFlag ? getUniqueTrxID() : null));

            KafkaTemplate<K, V> template = new KafkaTemplate<>(pf);
            template.setDefaultTopic(topicName);

            templateCache.put(key, template);
            return template;
        }
    }

    public <K, V> KafkaConsumer<K, V> getConsumer(String topicname) {
        return getConsumer(null, topicname);
    }

    /**
     * Returns the CACHED consumer for (group, topic). {@code KafkaConsumer} is NOT thread-safe:
     * the returned instance must only be used from a single thread. Use
     * {@link #createConsumer(String, String)} to get a dedicated instance.
     */
    @SuppressWarnings("unchecked")
    public synchronized <K, V> KafkaConsumer<K, V> getConsumer(String group, String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final ConsumerCacheKey key = new ConsumerCacheKey((group == null ) ? KafkaConstants.CST_NONE : group, topicName);
        KafkaConsumer<?, ?> cached = consumerCache.get(key);
        if (cached != null)
            return (KafkaConsumer<K, V>) cached;

        KafkaConsumer<K, V> consumer = createConsumer(group, topicName);
        consumerCache.put(key, consumer);
        return consumer;
    }

    /**
     * Creates a NEW, non-cached consumer configured for a topic (group may be null).
     * The caller owns it and must close it (try-with-resources).
     */
    public <K, V> KafkaConsumer<K, V> createConsumer(String group, String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        TopicConfig topicCfg = getTopicConfig(topicName);
        return new KafkaConsumer<>(applyClientProperties(
            ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers(), group, topicCfg)));
    }

    public <K, V> void setupMessageListener(String topicName, MessageListener<K, V> listener) {
        setupMessageListener(cfg.concurrency(), cfg.uuidID().toString(), topicName, AckMode.MANUAL_IMMEDIATE, listener);
    }

    public <K, V> void setupMessageListener(String topicName, String groupId, MessageListener<K, V> listener) {
        setupMessageListener(cfg.concurrency(), groupId, topicName, AckMode.MANUAL_IMMEDIATE, listener);
    }

    public <K, V> void setupMessageListener(String topicName, String groupId, AcknowledgingMessageListener<K, V> listener) {
        setupMessageListener(cfg.concurrency(), groupId, topicName, AckMode.MANUAL_IMMEDIATE, listener);
    }

    public <K, V> void setupMessageListener(String topicName, AcknowledgingMessageListener<K, V> listener) {
        setupMessageListener(cfg.concurrency(), cfg.uuidID().toString(), topicName, AckMode.MANUAL_IMMEDIATE, listener);
    }

    /**
     * Starts a listener container for (group, topic). If a container already exists for
     * the same (group, topic), it is stopped and replaced (whatever its concurrency).
     */
    public synchronized <K, V>  void setupMessageListener(int concurrency, String groupId, String topicName,
                                                          AckMode ackMode, GenericMessageListener<ConsumerRecord<K, V>> listener) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");
        Objects.requireNonNull(groupId,   "groupId must not be null.");
        Objects.requireNonNull(ackMode,   "ackMode must not be null.");
        Objects.requireNonNull(listener,  "Listener must not be null.");
        if (groupId.isEmpty() || topicName.isEmpty() || concurrency <= 0)
            throw new IllegalArgumentException("Invalid parameters for listener setup.");

        // User want to change the listener.
        removeMessageListener(topicName, groupId);

        TopicConfig topicCfg = getTopicConfig(topicName);
        if (concurrency > topicCfg.partitions())
            logger.warn("The concurrent threads requested is greater than the partitions (concurrency: {}, partitions: {}).",
                         concurrency, topicCfg.partitions());

        ContainerProperties props = new ContainerProperties(topicName);
        props.setAckMode(ackMode);

        ConcurrentMessageListenerContainer<K, V> container =
            new ConcurrentMessageListenerContainer<>(
                new DefaultKafkaConsumerFactory<>(applyClientProperties(
                    ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers(), groupId, topicCfg))
                ), props
            );

        container.setCommonErrorHandler(getErrorHandler(topicName));
        container.setupMessageListener(listener);
        container.setConcurrency(concurrency);
        container.start();

        listenerCache.put(new ListenerCacheKey(groupId, topicName), container);
        logger.debug("Listener started for topic {} group {}.", topicName, groupId);
    }

    /** Stops and removes the listener of the default group (sandbox id) for a topic. */
    public boolean removeMessageListener(String topicName) {
        return removeMessageListener(topicName, cfg.uuidID().toString());
    }

    /** Stops and removes the listener container of (group, topic), if any. */
    public synchronized boolean removeMessageListener(String topicName, String groupId) {
        ConcurrentMessageListenerContainer<?, ?> existing =
            listenerCache.remove(new ListenerCacheKey(groupId, topicName));
        if (existing == null)
            return false;

        close(existing);
        logger.debug("Listener removed for topic {} group {}.", topicName, groupId);
        return true;
    }

    public <K, V> void setupShareMessageListener(String topicName, MessageListener<K, V> listener) {
        setupShareMessageListener(cfg.concurrency(), cfg.uuidID().toString(), topicName, ShareAckMode.MANUAL, listener);
    }

    public <K, V> void setupShareMessageListener(String topicName, String groupId, MessageListener<K, V> listener) {
        setupShareMessageListener(cfg.concurrency(), groupId, topicName, ShareAckMode.MANUAL, listener);
    }

    public <K, V> void setupShareMessageListener(String topicName, AcknowledgingShareConsumerAwareMessageListener<K, V> listener) {
        setupShareMessageListener(cfg.concurrency(), cfg.uuidID().toString(), topicName, ShareAckMode.MANUAL, listener);
    }

    public <K, V> void setupShareMessageListener(String topicName, String groupId, AcknowledgingShareConsumerAwareMessageListener<K, V> listener) {
        setupShareMessageListener(cfg.concurrency(), groupId, topicName, ShareAckMode.MANUAL, listener);
    }

    public synchronized <K, V>  void setupShareMessageListener(int concurrency, String groupId, String topicName, ShareAckMode ackMode,
                                                               GenericMessageListener<ConsumerRecord<K, V>> listener) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");
        Objects.requireNonNull(groupId,   "groupId must not be null.");
        Objects.requireNonNull(ackMode,   "ackMode must not be null.");
        Objects.requireNonNull(listener,  "Listener must not be null.");
        if (groupId.isEmpty() || topicName.isEmpty() || concurrency <= 0)
            throw new IllegalArgumentException("Invalid parameters for share listener setup.");

        // User want to change the listener.
        removeShareMessageListener(topicName, groupId);

        TopicConfig topicCfg = getTopicConfig(topicName);
        if (concurrency > topicCfg.partitions())
            logger.warn("The concurrent threads requested is greater than the partitions (concurrency: {}, partitions: {}).",
                         concurrency, topicCfg.partitions());

        // Pre-create the DLT template now, so that listener threads never have to create it
        // (and therefore never wait for the sandbox monitor) when they publish to the DLT.
        if (!topicCfg.dltName().isEmpty())
            getKafkaTemplate(topicCfg.dltName(), false);

        ContainerProperties props = new ContainerProperties(topicName);
        props.setShareAckMode(ackMode);

        ShareKafkaMessageListenerContainer<K, V> container =
            new ShareKafkaMessageListenerContainer<>(
                new DefaultShareConsumerFactory<>(applyClientProperties(
                    ConfigProvider.buildShareConsumerConfig(brokerLifecycle.getBootstrapServers(), groupId, topicCfg))
                ), props
            );

        container.setShareConsumerRecordRecoverer(getShareConsumerRecordHandler(topicName));
        container.setupMessageListener(listener);
        container.setConcurrency(concurrency);
        container.start();

        shareListenerCache.put(new ListenerCacheKey(groupId, topicName), container);
        logger.debug("ShareListener started for topic {} group {}.", topicName, groupId);
    }

    /** Stops and removes the share listener of the default group (sandbox id) for a topic. */
    public boolean removeShareMessageListener(String topicName) {
        return removeShareMessageListener(topicName, cfg.uuidID().toString());
    }

    /** Stops and removes the share listener container of (group, topic), if any. */
    public synchronized boolean removeShareMessageListener(String topicName, String groupId) {
        ShareKafkaMessageListenerContainer<?, ?> existing =
            shareListenerCache.remove(new ListenerCacheKey(groupId, topicName));
        if (existing == null)
            return false;

        close(existing);
        logger.debug("ShareListener removed for topic {} group {}.", topicName, groupId);
        return true;
    }

    /**
     * Configures the initial offset reset policy for a Kafka share group.
     *
     * <p>This is a group configuration, not a {@code ConsumerConfig} property.
     * It must therefore be applied through the AdminClient before the group
     * starts consuming records.</p>
     *
     * @param groupId the share group to configure
     */
    public void configureShareGroupOffsetReset(String groupId) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(groupId, "groupId must not be null.");
        if (groupId.isBlank())
            throw new IllegalArgumentException("groupId must not be blank.");

        ConfigResource resource = new ConfigResource(ConfigResource.Type.GROUP, groupId);
        ConfigEntry entry = new ConfigEntry(
            KafkaConstants.CST_SHARE_AUTO_OFFSET_RESET_CONFIG,
            KafkaConstants.CST_AUTO_OFFSET_RESET_CONFIG
        );

        try {
            getAdminClient()
                .incrementalAlterConfigs(Map.of(
                    resource,
                    List.of(new AlterConfigOp(entry, AlterConfigOp.OpType.SET))
                ))
                .all()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            // The broker acknowledges the change before the share coordinator applies it.
            // To be removed with a future release of EmbeddedKafkaKraftBroker.
            Thread.sleep(KafkaConstants.CST_SHARE_GROUP_CONFIG_PROPAGATION_MS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while configuring share group " + groupId + ".", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to configure share group " + groupId + ".", ex);
        }
    }

    /**
     * Sets the committed offsets of a consumer group (administrative operation, AdminClient).
     * Each requested offset is clamped to [0, log-end-offset].
     * <p>
     * The group must have NO active member (Kafka rejects the change otherwise). It is
     * created if it does not exist yet.
     */
    public void seekConsumerGroupOffsets(String topicName, String groupId, Map<Integer, Long> partitionOffsets) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName,        "TopicName must not be null.");
        Objects.requireNonNull(groupId,          "GroupId must not be null.");
        Objects.requireNonNull(partitionOffsets, "Partition offsets must not be null.");
        if (groupId.isEmpty() || topicName.isEmpty() || partitionOffsets.isEmpty())
            throw new IllegalArgumentException("Invalid parameters for consumer setup.");

        // Note: the previous implementation used assign() + seek() + poll() + commitSync().
        // The poll() moved the position past the fetched records, so the committed offsets
        // were NOT the requested ones. The AdminClient commits exactly what is asked.
        AdminClient admin = getAdminClient();
        Map<TopicPartition, OffsetSpec> latestSpecs = new HashMap<>();
        partitionOffsets.keySet().forEach(p -> latestSpecs.put(new TopicPartition(topicName, p), OffsetSpec.latest()));

        try {
            Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                admin.listOffsets(latestSpecs).all().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            Map<TopicPartition, OffsetAndMetadata> target = new HashMap<>();
            partitionOffsets.forEach((partition, offset) -> {
                Objects.requireNonNull(offset, "Offset must not be null for partition " + partition + ".");
                TopicPartition tp = new TopicPartition(topicName, partition);
                long end = ends.get(tp).offset();
                target.put(tp, new OffsetAndMetadata(Math.max(0L, Math.min(offset, end))));
            });

            admin.alterConsumerGroupOffsets(groupId, target).all()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while committing offsets for group " + groupId + " on topic " + topicName, ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to commit offsets for group " + groupId + " on topic " + topicName, ex);
        }
    }

    public ConsumerGroupMonitor getConsumerGroupMonitor() {
        brokerLifecycle.requireStarted();
        ConsumerGroupMonitor monitor = new ConsumerGroupMonitor(this);
        monitorRegistry.add(monitor);
        return monitor;
    }

    public void unregisterMonitor(ConsumerGroupMonitor monitor) {
        monitorRegistry.remove(monitor);
    }

    /**
     * Publishes a copy of a consumed record to the DLT of its source topic.
     * The original record is not modified (its headers are copied).
     *
     * @return {@code true} if published, {@code false} if the source topic has no DLT
     *         (the record is then dropped, with a warning).
     */
    public <K, V> boolean publishToDlt(String sourceTopic, ConsumerRecord<K, V> record, Throwable cause) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(sourceTopic, "sourceTopic must not be null.");
        Objects.requireNonNull(record, "record must not be null.");

        TopicConfig topicCfg = getTopicConfig(sourceTopic);
        String dltName = topicCfg.dltName();
        if (dltName.isEmpty()) {
            logger.warn("No DLT configured for topic {}; dropping rejected record at partition {} offset {}.",
                sourceTopic, record.partition(), record.offset());
            return false;
        }

        // COPY the headers: the producer makes the headers of the record it sends read-only.
        // Sharing them would modify — and then freeze — the headers of the consumed record.
        RecordHeaders headers = new RecordHeaders(record.headers().toArray());
        if (cause != null) {
            String why = (cause.getMessage() != null) ? cause.getMessage() : cause.getClass().getName();
            headers.add(KafkaConstants.CST_HEADER_FLINK_DLT_CAUSE, why.getBytes(StandardCharsets.UTF_8));
        }

        ProducerRecord<K, V> dltRecord = new ProducerRecord<>(dltName, null, record.key(), record.value(), headers);

        KafkaTemplate<K, V> dltTemplate = getKafkaTemplate(dltName, false);
        dltTemplate.send(dltRecord).join();
        return true;
    }

    public void flushDLTForTopic(String sourceTopic) throws Exception {

        brokerLifecycle.requireStarted();
        TopicConfig topicCfg = getTopicConfig(sourceTopic);
        String dltName = topicCfg.dltName();

        if (dltName.isEmpty())
            throw new IllegalStateException("No DLT configured for topic: " + sourceTopic);

        flushTopic(dltName);
    }

    /** Deletes every record of a topic (cleanup.policy=delete), up to the high watermark. */
    public void flushTopic(String topic) throws Exception {
        Objects.requireNonNull(topic, "topic must not be null.");
        AdminClient adminClient = brokerLifecycle.getAdminClient();

        // Discover all partitions.
        TopicDescription description = adminClient
            .describeTopics(List.of(topic))
            .allTopicNames()
            .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .get(topic);

        // Prepare the deletion request.
        Map<TopicPartition, RecordsToDelete> records = new HashMap<>();
        for (var partition : description.partitions()) {

            TopicPartition tp = new TopicPartition(topic, partition.partition());
            // Delete up to the partition high watermark.
            records.put(tp, RecordsToDelete.beforeOffset(-1L));
        }

        // Execute deletion and wait for completion.
        var result = adminClient.deleteRecords(records);
        result.all().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    public boolean isStarted() {
      return brokerLifecycle.isStarted();
    }

    public KafkaConfig getCfg() {
        return cfg;
    }

    public String getBootstrapServers() {
        return brokerLifecycle.getBootstrapServers();
    }

    public Map<String,Object> buildProducerConfig() {
        return applyClientProperties(ConfigProvider.buildProducerConfig(brokerLifecycle.getBootstrapServers()));
    }

    public Map<String, Object> buildConsumerConfig() {
        return applyClientProperties(ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers()));
    }

    public Map<String, Object> buildShareConsumerConfig() {
       return applyClientProperties(ConfigProvider.buildShareConsumerConfig(brokerLifecycle.getBootstrapServers()));
    }

    /** Topics present on the broker (LIVE metadata), internal topics excluded. */
    public Set<String> getTopics() {
        try {
            return brokerLifecycle.getTopics().stream()
                .filter(t -> !TopicConfig.isReservedTopicName(t))
                .collect(Collectors.toUnmodifiableSet());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while retrieving topics from broker.", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to retrieve topics from broker.", ex);
        }
    }

    public AdminClient getAdminClient() {
        return brokerLifecycle.getAdminClient();
    }

    public Map<MetricName, ? extends Metric> getBrokerMetrics() {
        return brokerLifecycle.getBrokerMetrics();
    }

    public KafkaDashboard getDashboardData() throws Exception {
        AdminClient adm = brokerLifecycle.getAdminClient();

        // 1. Cluster infos.
        DescribeClusterResult cluster = adm.describeCluster();
        String clusterId  = cluster.clusterId().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        String clusterIp  = getBootstrapServers();
        int brokers       = cluster.nodes().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS).size();
        String controller = cluster.controller().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS).toString();

        // 2. List and details of Topics.
        Set<String> topicNames = adm.listTopics().names().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        DescribeTopicsResult topicDetails = adm.describeTopics(topicNames);
        Map<String, TopicDescription> descriptions =
            topicDetails.allTopicNames().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        List<TopicSummary> summaries = descriptions.values().stream()
            .map(d -> new TopicSummary(
                d.name(),
                d.partitions().size(),
                d.partitions().isEmpty() ? (short) 0 : (short) d.partitions().get(0).replicas().size(),
                "N/A" // Requires a describeConfigs call to be precise.
            ))
            .toList();

        // 3. Lags.
        List<GroupLagSummary> groupLagSummaries = calculateConsumerGroupsLag(adm);
        return new KafkaDashboard(clusterId, clusterIp, brokers, controller, summaries, groupLagSummaries);
    }

    /**
     * Error handler used by the listener containers of a topic: retry policy of
     * {@code topicName}, then publication to the DLT of the record's OWN source topic.
     * <p>
     * The DLT is resolved per record ({@code record.topic()}), so the handler can safely be
     * shared by a container factory serving several topics: a record whose topic has no
     * DLT (or is not registered) is logged and skipped after its retries, it is never sent
     * to the DLT of another topic.
     */
    public synchronized DefaultErrorHandler getErrorHandler(String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "Topic name must not be null.");
        final ErrorHandleCacheKey key = new ErrorHandleCacheKey(topicName);

        // Reuse existing handler.
        DefaultErrorHandler handler = errorHandlerCache.get(key);
        if (handler != null)
            return handler;

        // Retrieve source topic configuration.
        TopicConfig topicCfg = getTopicConfig(topicName);

        final String dltName = topicCfg.dltName();
        if (!dltName.isEmpty()) {
            if (!getTopicRegistry().containsKey(dltName))
                throw new IllegalStateException("DLT is not registered: " + dltName);

            // Pre-create the non-transactional DLT template (avoids creating it from a listener thread).
            getKafkaTemplate(dltName, false);
            // To be completed  ... Next release.
            // getKafkaTemplate(dltName, TRANSACTIONAL_ACK_MODES.contains(ackMode));
        }

        // Use the retry policy of the source topic.
        handler = buildErrorHandler(topicCfg.retryInterval(), topicCfg.retryAttempts());
        errorHandlerCache.put(key, handler);
        return handler;
    }

    /**
     * Recoverer of the share listener containers: called when the listener throws.
     * <ul>
     *   <li>DLT configured for the record's source topic and published → {@code REJECT}
     *       (archived on the source topic, a copy is in the DLT).</li>
     *   <li>No DLT for the record's source topic → {@code REJECT}, with a warning (record dropped).</li>
     *   <li>DLT publication failed → {@code RELEASE}: the record is redelivered (up to the
     *       share group delivery count limit) instead of being lost.</li>
     * </ul>
     * Like {@link #getErrorHandler(String)}, the DLT is resolved from {@code record.topic()}.
     */
    public synchronized ShareConsumerRecordRecoverer getShareConsumerRecordHandler(String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "Topic name must not be null.");
        final ErrorHandleCacheKey key = new ErrorHandleCacheKey(topicName);

        ShareConsumerRecordRecoverer cached = consumerRecordRecovererCache.get(key);
        if (cached != null) {
            return cached;
        }

        getTopicConfig(topicName); // Validates that the topic is registered.

        ShareConsumerRecordRecoverer recoverer = (record, ex) -> {
            final String source = record.topic();
            final TopicConfig sourceCfg = getTopicRegistry().get(source);
            if (sourceCfg == null || sourceCfg.dltName().isEmpty()) {
                logger.warn("No DLT for topic {}; rejecting record at partition {} offset {}.",
                    source, record.partition(), record.offset(), ex);
                return AcknowledgeType.REJECT;
            }

            try {
                publishToDlt(source, record, ex);
                return AcknowledgeType.REJECT;
            } catch (RuntimeException publishFailure) {
                logger.error("Failed to publish record to DLT {}; releasing it: topic={}, partition={}, offset={}.",
                    sourceCfg.dltName(), source, record.partition(), record.offset(), publishFailure);
                return AcknowledgeType.RELEASE;
            }
        };

        consumerRecordRecovererCache.put(key, recoverer);
        return recoverer;
    }

    @Override
    public String toString() {
        String ports = brokerLifecycle.isStarted() ? brokerLifecycle.getBootstrapServers() : "<stopped>";
        return "KafkaSandbox[id=" + cfg.uuidID() +
               ", cluster=" + cfg.clusters() +
               ", clusterPartitions=" + cfg.clusterPartitions() +
               ", concurrency=" + cfg.concurrency() +
               ", autoCreateTopic=" + cfg.autoCreateTopic() +
               ", ports=" + ports + "]";
    }

    /**
     * Lag of every consumer group (consumer and classic protocols; share groups are not covered).
     * Batched: one describe, one list-offsets for the groups, one list-offsets for the log ends.
     * A group (or partition) in error does not fail the whole computation.
     */
    private List<GroupLagSummary> calculateConsumerGroupsLag(AdminClient adm) throws Exception {
        // 1. List all groups (universal API listGroups), keep consumer & classic groups.
        Collection<GroupListing> allGroups =
            adm.listGroups().all().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        List<String> groupIds = allGroups.stream()
            .filter(g -> g.type().map(t -> t == GroupType.CONSUMER || t == GroupType.CLASSIC).orElse(true))
            .map(GroupListing::groupId)
            .distinct()
            .toList();

        if (groupIds.isEmpty())
            return List.of();

        // 2. Batched requests: real state + committed offsets of every group.
        Map<String, KafkaFuture<ConsumerGroupDescription>> describedGroups =
            adm.describeConsumerGroups(groupIds).describedGroups();
        Map<String, ListConsumerGroupOffsetsSpec> specs = new HashMap<>();
        groupIds.forEach(id -> specs.put(id, new ListConsumerGroupOffsetsSpec()));
        ListConsumerGroupOffsetsResult offsetsResult = adm.listConsumerGroupOffsets(specs);

        Map<String, String> status = new LinkedHashMap<>();
        Map<String, Map<TopicPartition, Long>> committedByGroup = new HashMap<>();
        Set<TopicPartition> allPartitions = new HashSet<>();

        for (String groupId : groupIds) {
            try {
                status.put(groupId, describedGroups.get(groupId)
                    .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS).groupState().toString());
            } catch (Exception ex) {
                restoreInterrupt(ex);
                status.put(groupId, "UNKNOWN");
                logger.debug("Cannot describe group {}:", groupId, ex);
            }

            try {
                Map<TopicPartition, Long> committed = new HashMap<>();
                offsetsResult.partitionsToOffsetAndMetadata(groupId)
                    .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .forEach((tp, om) -> { if (om != null) committed.put(tp, om.offset()); });
                committedByGroup.put(groupId, committed);
                allPartitions.addAll(committed.keySet());
            } catch (Exception ex) {
                restoreInterrupt(ex);
                status.put(groupId, "ERROR");
                logger.warn("Cannot list the offsets of group {}:", groupId, ex);
            }
        }

        // 3. Log End Offsets (LEO) of every partition, in one request; resolved per partition.
        Map<TopicPartition, Long> endOffsets = new HashMap<>();
        if (!allPartitions.isEmpty()) {
            Map<TopicPartition, OffsetSpec> latestSpecs = allPartitions.stream()
                .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
            ListOffsetsResult listOffsets = adm.listOffsets(latestSpecs);
            for (TopicPartition tp : allPartitions) {
                try {
                    endOffsets.put(tp, listOffsets.partitionResult(tp)
                        .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS).offset());
                } catch (Exception ex) {
                    // E.g. the partition disappeared between the calls.
                    restoreInterrupt(ex);
                    logger.debug("Cannot get the log end offset of {}:", tp, ex);
                }
            }
        }

        // 4. Total lag per group (sum of the per-partition gaps; never negative).
        List<GroupLagSummary> summaries = new ArrayList<>();
        for (String groupId : groupIds) {
            long totalLag = 0;
            Map<TopicPartition, Long> committed = committedByGroup.getOrDefault(groupId, Map.of());
            for (Map.Entry<TopicPartition, Long> e : committed.entrySet()) {
                Long end = endOffsets.get(e.getKey());
                if (end != null)
                    totalLag += Math.max(0, end - e.getValue());
            }
            summaries.add(new GroupLagSummary(groupId, totalLag, status.get(groupId)));
        }
        return summaries;
    }

    private <V, K> ProducerFactory<K, V> buildProducerFactory(TopicConfig topicCfg, String trxID) {
        brokerLifecycle.requireStarted();
        final String bootstrap = brokerLifecycle.getBootstrapServers();
        Map<String, Object> props = (trxID != null)
            ? ConfigProvider.buildTransactionalProducerConfig(bootstrap, topicCfg, trxID)
            : ConfigProvider.buildProducerConfig(bootstrap, topicCfg);
        return new DefaultKafkaProducerFactory<>(applyClientProperties(props));
    }

    private DefaultErrorHandler buildErrorHandler(long retryInterval, long retryAttempts) {
        if (retryInterval <= 0)
            throw new IllegalArgumentException("Retry interval must be > 0.");
        if (retryAttempts < 0)
            throw new IllegalArgumentException("Retry attempts must be >= 0.");

        // The DLT is resolved from the source topic of EACH record; the template is the one of that DLT.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
            producerRecord -> this.<Object, Object>getKafkaTemplate(producerRecord.topic(), false),
            false,
            (record, ex) -> resolveDltPartition(record.topic())
        );

        // Preserve original record information.
        recoverer.setAppendOriginalHeaders(true);
        recoverer.setRetainExceptionHeader(true);

        // Verify DLT publication.
        recoverer.setFailIfSendResultIsError(true);

        // No DLT for the record's topic: log and skip (do not fail the container).
        recoverer.setThrowIfNoDestinationReturned(false);

        // Retry policy.
        DefaultErrorHandler errorHandler =
            new DefaultErrorHandler(
                recoverer,
                new FixedBackOff(
                    retryInterval,
                    retryAttempts
                )
            );

        // Commit recovered offsets with MANUAL_IMMEDIATE.
        errorHandler.setCommitRecovered(true);

        // Non-retryable exceptions.
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
        return errorHandler;
    }

    private TopicPartition resolveDltPartition(String sourceTopic) {
        TopicConfig sourceCfg = getTopicRegistry().get(sourceTopic);
        if (sourceCfg == null || sourceCfg.dltName().isEmpty()) {
            logger.warn("No DLT registered for topic {}; the failed record is skipped.", sourceTopic);
            return null;
        }
        return new TopicPartition(sourceCfg.dltName(), KafkaConstants.CST_PARTITION_DLT);
    }

    private Map<String, Object> applyClientProperties(Map<String, Object> props) {
        clientProperties.forEach(props::putIfAbsent);
        return props;
    }

    private static void restoreInterrupt(Exception ex) {
        if (ex instanceof InterruptedException)
            Thread.currentThread().interrupt();
    }

    private String getUniqueTrxID() {
        return KafkaConstants.CST_TRX_PREFIX + UUID.randomUUID();
    }

    private void close(ConsumerGroupMonitor cgm) {
        try { cgm.close(); } catch (Exception ex) {
            logger.warn("Exception stopping monitor:", ex);
        }
    }

    private void close(KafkaConsumer<?, ?> consumer) {
        try { consumer.wakeup(); } catch (Exception ex) {
            logger.warn("Exception wakingup consumer:", ex);
        }
        try { consumer.close(); } catch (Exception ex) {
            logger.warn("Exception closing consumer:", ex);
        }
    }

    private void close(Producer<?, ?> producer) {
        try { producer.flush(); } catch (Exception ex) {
            logger.warn("Exception flushing producer:", ex);
        }
        try { producer.close(Duration.ZERO); } catch (Exception ex) {
            logger.warn("Exception closing producer:", ex);
        }
    }

    private void close(KafkaTemplate<?, ?> template) {
        try { template.flush(); } catch (Exception ex) {
            logger.warn("Exception flushing template:", ex);
        }
        try { template.destroy(); } catch (Exception ex) {
            logger.warn("Exception destroying template:", ex);
        }
        // KafkaTemplate.destroy() does not close a factory it did not create:
        // close it explicitly, otherwise its cached producers stay alive.
        try {
            if (template.getProducerFactory() instanceof DisposableBean factory)
                factory.destroy();
        } catch (Exception ex) {
            logger.warn("Exception destroying producer factory:", ex);
        }
    }

    private void close(ConcurrentMessageListenerContainer<?, ?> listener) {
        try { listener.stop(); } catch (Exception ex) {
            logger.warn("Exception stopping listener container:", ex);
        }

        if (listener.isRunning()) { // Let the listener drain its messages.
            try {
                Thread.sleep(KafkaConstants.CST_POLL_DURATION);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                logger.warn("Interrupted while waiting for listener container:", ex);
            }
        }

        try { listener.destroy(); } catch (Exception ex) {
            logger.warn("Exception destroying listener container:", ex);
        }
    }

    private void close(ShareKafkaMessageListenerContainer<?, ?> listener) {
        try { listener.stop(); } catch (Exception ex) {
            logger.warn("Exception stopping listener container:", ex);
        }

        if (listener.isRunning()) { // Let the listener drain its messages.
            try {
                Thread.sleep(KafkaConstants.CST_POLL_DURATION);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                logger.warn("Interrupted while waiting for listener container:", ex);
            }
        }

        try { listener.destroy(); } catch (Exception ex) {
            logger.warn("Exception destroying listener container:", ex);
        }
    }

    @Override
    public void preProcess(TopicConfig topicConfig) {
        brokerLifecycle.requireStarted();
    }

    @Override
    public void postProcess(TopicConfig topicConfig) {
        brokerLifecycle.syncTopic(topicConfig);
    }
}
