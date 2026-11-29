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
 *
 * KafkaSandbox
 * ------------
 * A self-contained Kafka sandbox for local development and integration tests.
 * By default it starts an in-process EmbeddedKafkaKraftBroker (no external
 * infrastructure needed).  When bootstrapServers() is supplied to the builder
 * it connects to an already-running external cluster instead.
 *
 * Broker selection is handled by the BrokerLifecycle strategy:
 *   EmbeddedBrokerLifecycle — in-process KRaft broker (default).
 *   ExternalBrokerLifecycle — external cluster (Docker, Confluent Cloud, MSK…).
 */
package org.rd.fullstack.springbooteda.util.kafka;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.clients.admin.DescribeTopicsResult;
import org.apache.kafka.clients.admin.GroupListing;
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
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

public class KafkaSandbox extends AbstractTopicHandler<KafkaSandbox> implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(KafkaSandbox.class);

    // To be completed ... Next release. See DLT setup.
    //private static final EnumSet<AckMode> TRANSACTIONAL_ACK_MODES =
    // EnumSet.of(AckMode.MANUAL_IMMEDIATE, AckMode.MANUAL);

    // Strategy: selects embedded or external broker at build() time.
    private final KafkaConfig     cfg;
    private final BrokerLifecycle brokerLifecycle;

    // Note: Caches grow unbounded throughout the lifetime of this sandbox instance.
    //       This should not be an issue, as cached items remain in memory
    //       for the lifetime of the process.
    //       During shutdown, ensure that all resources are properly released. 
    private final Map<ErrorHandleCacheKey, DefaultErrorHandler>          errorHandlerCache;
    private final Map<ErrorHandleCacheKey, ShareConsumerRecordRecoverer> consumerRecordRecovererCache;

    private final Map<ProducerCacheKey, Producer<?, ?>>                                producerCache;
    private final Map<TemplateCacheKey, KafkaTemplate<?, ?>>                           templateCache;
    private final Map<ConsumerCacheKey, KafkaConsumer<?, ?>>                           consumerCache;
    private final Map<ListenerCacheKey, ConcurrentMessageListenerContainer<?, ?>>      listenerCache;
    private final Map<ListenerCacheKey, ShareKafkaMessageListenerContainer<?, ?>> shareListenerCache;

    private final Set<ConsumerGroupMonitor> monitorRegistry;

    private record ErrorHandleCacheKey(String topicName) {}
    private record ProducerCacheKey(String topicName, String suffix) {}
    private record TemplateCacheKey(String topicName, String suffix) {}
    private record ConsumerCacheKey(String groupId, String topicName) {}
    private record ListenerCacheKey(int concurrency, String groupId, String topicName) {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder extends AbstractTopicHandler<Builder> {

        private int clusters          = KafkaConstants.CST_NBR_CLUSTERS_DEFAULT;
        private int clusterPartitions = KafkaConstants.CST_NBR_CLUSTERS_PARTITIONS_DEFAULT;
        private int concurrency       = KafkaConstants.CST_NBR_CONCURRENCY_DEFAULT;

        private boolean autoCreateTopic          = false;
        private boolean autoStart                = false;
        private String  externalBootstrapServers = null; // null → use embedded broker.

        /**
         * @deprecated Due to a bug in the current version of EmbeddedKafkaKraftBroker, only a single
         * cluster is supported. This method is a no-op and will be re-enabled in a future release.
         */
        @Deprecated
        public Builder clusters(int clusters) {
            if (clusters != 1) {
                logger.warn("Due to an existing bug, only 1 cluster is supported. Ignoring the value {}.", clusters);
            }
            // Do nothing, as it's forced to 1.
            return this;
        }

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

        public KafkaSandbox build() {
            KafkaConfig cfg = new KafkaConfig(
                UUID.randomUUID(), clusters, clusterPartitions, concurrency, autoCreateTopic
            );

            BrokerLifecycle lifecycle = (externalBootstrapServers != null)
                ? new ExternalBrokerLifecycle(externalBootstrapServers, autoCreateTopic)
                : new EmbeddedBrokerLifecycle();

            KafkaSandbox kafkaSandbox = new KafkaSandbox(cfg, lifecycle, getTopicRegistry());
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
                         Map<String, TopicConfig> topicRegistry) {
        super(topicRegistry);
        this.cfg             = Objects.requireNonNull(cfg, "KafkaConfig must not be null.");
        this.brokerLifecycle = Objects.requireNonNull(brokerLifecycle, "BrokerLifecycle must not be null.");

        this.errorHandlerCache            = new HashMap<>();
        this.consumerRecordRecovererCache = new HashMap<>();

        this.producerCache      = new HashMap<>();
        this.templateCache      = new HashMap<>();
        this.consumerCache      = new HashMap<>();
        this.listenerCache      = new HashMap<>();
        this.shareListenerCache = new HashMap<>();
        this.monitorRegistry    = new HashSet<>();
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

        monitorRegistry.forEach(m -> { close(m); });
        consumerCache.forEach((key,value) -> { close(value); });
        listenerCache.forEach((key,value) -> { close(value); });
        shareListenerCache.forEach((key,value) -> { close(value); });
        templateCache.forEach((key,value) -> { close(value); });
        producerCache.forEach((key,value) -> { close(value); });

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

    @SuppressWarnings("unchecked")
    public synchronized <K, V> Producer<K, V> getProducer(String topicName, boolean indTrxFlag) {
        brokerLifecycle.requireStarted();        
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final ProducerCacheKey key =
            new ProducerCacheKey(topicName,
                (indTrxFlag ? KafkaConstants.CST_TRX_TRX_POSTFIX : KafkaConstants.CST_TRX_NO_TRX_POSTFIX));

        // Fast path: return the cached producer without acquiring the sandbox monitor.
        Producer<?, ?> cached = producerCache.get(key);
        if (cached != null)
            return (Producer<K, V>) cached;

        final TopicConfig topicConfig = getTopicConfig(topicName);
        Producer<K, V> created =
            new KafkaProducer<>(
                ConfigProvider.buildProducerConfig(brokerLifecycle.getBootstrapServers(), topicConfig,
                (indTrxFlag ? Optional.of(getUniqueTrxID()) : Optional.empty()))
            );
        
        if (indTrxFlag) {
            try {
                created.initTransactions();
            } catch (RuntimeException ex) {
                created.close(Duration.ZERO);
                throw ex;
            }
        }

        Producer<?, ?> previous = producerCache.putIfAbsent(key, created);
        if (previous != null)
            throw new IllegalStateException("Producer was already in MAP ???");

        return created;
    }

    public <K, V> KafkaTemplate<K, V> getKafkaTemplate(String topicName) {
        return getKafkaTemplate(topicName, false);
    }

    @SuppressWarnings("unchecked")
    public synchronized <K, V> KafkaTemplate<K, V> getKafkaTemplate(String topicName, boolean indTrxFlag) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final TemplateCacheKey key =
            new TemplateCacheKey(topicName,
                (indTrxFlag ? KafkaConstants.CST_TRX_TRX_POSTFIX : KafkaConstants.CST_TRX_NO_TRX_POSTFIX));

        KafkaTemplate<?, ?> cached = templateCache.get(key);
        if (cached != null)
            return (KafkaTemplate<K, V>) cached;

        final TopicConfig cfg = getTopicConfig(topicName);
        ProducerFactory<K, V> pf = buildProducerFactory(cfg,
            (indTrxFlag ? Optional.of(getUniqueTrxID()) : Optional.empty()));

        KafkaTemplate<K, V> template = new KafkaTemplate<>(pf);
        template.setDefaultTopic(topicName);

        KafkaTemplate<?, ?> previous = templateCache.putIfAbsent(key, template);
        if (previous != null)
            throw new IllegalStateException("KafkaTemplate was already in MAP ???");

        return template;
    }

    public <K, V> KafkaConsumer<K, V> getConsumer(String topicname) {
        return getConsumer(null, topicname);
    }

    @SuppressWarnings("unchecked")
    public synchronized <K, V> KafkaConsumer<K, V> getConsumer(String group, String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");

        final ConsumerCacheKey key = new ConsumerCacheKey((group == null ) ? KafkaConstants.CST_NONE : group, topicName);
        KafkaConsumer<?, ?> cached = consumerCache.get(key);
        if (cached != null)
            return (KafkaConsumer<K, V>) cached;
        
        TopicConfig cfg = getTopicConfig(topicName);
        KafkaConsumer<K, V> consumer = new KafkaConsumer<>(
            ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers(), group, cfg)
        );

        KafkaConsumer<?, ?> previous = consumerCache.putIfAbsent(key, consumer);
        if (previous != null)
            throw new IllegalStateException("KafkaConsumer was already in MAP ???");

        return consumer;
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

    public synchronized <K, V>  void setupMessageListener(int concurrency, String groupId, String topicName,
                                                          AckMode ackMode, GenericMessageListener<ConsumerRecord<K, V>> listener) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "topicName must not be null.");
        Objects.requireNonNull(groupId,   "groupId must not be null.");
        Objects.requireNonNull(ackMode,   "ackMode must not be null.");
        Objects.requireNonNull(listener,  "Listener must not be null.");
        if (groupId.isEmpty() || topicName.isEmpty() || concurrency <= 0)
            throw new IllegalArgumentException("Invalid parameters for listener setup.");

        final ListenerCacheKey key = new ListenerCacheKey(concurrency, groupId, topicName);

        // User want to change the listener.
        if (listenerCache.containsKey(key)) {
            close(listenerCache.get(key));
            listenerCache.remove(key);
        }

        TopicConfig cfg = getTopicConfig(topicName);
        if (concurrency > cfg.partitions())
            logger.warn("The concurrent threads requested is greater than the partitions (concurrency: {}, partitions: {}).",
                         concurrency, cfg.partitions());

        ContainerProperties props = new ContainerProperties(topicName);
        props.setAckMode(ackMode);

        ConcurrentMessageListenerContainer<K, V> container =
            new ConcurrentMessageListenerContainer<>(
                new DefaultKafkaConsumerFactory<>(
                    ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers(), groupId, cfg)
                ), props
            );

        container.setCommonErrorHandler(getErrorHandler(topicName)); 
        container.setupMessageListener(listener);
        container.setConcurrency(concurrency);
        container.start();

        ConcurrentMessageListenerContainer<?, ?> previous = listenerCache.putIfAbsent(key, container);
        if (previous != null)
            throw new IllegalStateException("ConcurrentMessageListenerContainer was already in MAP ???");

        logger.debug("Listener started for topic {} group {}.", topicName, groupId);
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

        final ListenerCacheKey key = new ListenerCacheKey(concurrency, groupId, topicName);

        // User want to change the listener.
        if (shareListenerCache.containsKey(key)) {
            close(shareListenerCache.get(key));
            shareListenerCache.remove(key);
        }

        TopicConfig cfg = getTopicConfig(topicName);
        if (concurrency > cfg.partitions())
            logger.warn("The concurrent threads requested is greater than the partitions (concurrency: {}, partitions: {}).",
                         concurrency, cfg.partitions());

        ContainerProperties props = new ContainerProperties(topicName);
        props.setShareAckMode(ackMode);

        ShareKafkaMessageListenerContainer<K, V> container =
            new ShareKafkaMessageListenerContainer<>(
                new DefaultShareConsumerFactory<>(
                    ConfigProvider.buildShareConsumerConfig(brokerLifecycle.getBootstrapServers(), groupId, cfg)
                ), props
            );

        container.setShareConsumerRecordRecoverer(getShareConsumerRecordHandler(topicName));
        container.setupMessageListener(listener);
        container.setConcurrency(concurrency);
        container.start();

        ShareKafkaMessageListenerContainer<?, ?> previous = shareListenerCache.putIfAbsent(key, container);
        if (previous != null)
            throw new IllegalStateException("ShareKafkaMessageListenerContainer was already in MAP ???");

        logger.debug("ShareListener started for topic {} group {}.", topicName, groupId);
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

            // Wait for the share group configuration to be applied.
            // To be fixed in a future release of EmbeddedKafkaKraftBroker.  
            // Currently, the group configuration is not applied immediately.
            Thread.sleep(KafkaConstants.CST_REQUEST_TIMEOUT_MS_CONFIG); 
        } catch (InterruptedException ex) {
            throw new IllegalStateException("Interrupted while configuring share group " + groupId + ".", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to configure share group " + groupId + ".", ex);
        }
    }

    public void seekConsumerGroupOffsets(String topicName, String groupId, Map<Integer, Long> partitionOffsets) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName,        "TopicName must not be null.");
        Objects.requireNonNull(groupId,          "GroupId must not be null.");
        Objects.requireNonNull(partitionOffsets, "Partition offsets must not be null.");
        if (groupId.isEmpty() || topicName.isEmpty() || partitionOffsets.isEmpty())
            throw new IllegalArgumentException("Invalid parameters for consumer setup.");

        // Note: This method uses assign() (manual partition assignment) rather than subscribe().
        // The consumer will not trigger a group rebalance, so the committed offsets are written
        // directly to the group coordinator without joining the group. This is intentional for
        // administrative offset management, but the consumer group must already exist.
        KafkaConsumer<?, ?> consumer = getConsumer(groupId, topicName);
        try {
            List<TopicPartition> tps = partitionOffsets.keySet()
                .stream()
                .map(p -> new TopicPartition(topicName, p))
                .toList();

            consumer.assign(tps);

            // Move the offsets to the desired position.
            for (TopicPartition tp : tps) {
                long offset = partitionOffsets.get(tp.partition());
                long end = consumer.endOffsets(List.of(tp)).get(tp);
                consumer.seek(tp, Math.min(offset, end));
            }

            consumer.poll(Duration.ofMillis(KafkaConstants.CST_POLL_DURATION));
            consumer.commitSync();
        } catch (Exception ex) {
            logger.warn("Failed to seek/commit offsets for group {} on topic {}: {}.", groupId, topicName, ex);
            throw new IllegalStateException("Failed to seek/commit offsets for group " + groupId + " on topic " + topicName, ex);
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

    public <K, V> void publishToDlt(String sourceTopic, ConsumerRecord<K, V> record, Throwable cause) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(sourceTopic, "sourceTopic must not be null.");
        Objects.requireNonNull(record, "record must not be null.");

        TopicConfig topicCfg = getTopicConfig(sourceTopic);
        String dltName = topicCfg.dltName();
        if (dltName == null || dltName.isBlank()) {
            logger.warn("No DLT configured for topic {}; dropping rejected record at partition {} offset {}.",
                sourceTopic, record.partition(), record.offset());
            return;
        }

        ProducerRecord<K, V> dltRecord = new ProducerRecord<>(dltName, null, record.key(), record.value(), record.headers());

        if (cause != null) {
            dltRecord.headers().add(
                KafkaConstants.CST_HEADER_FLINK_DLT_CAUSE,
                cause.getMessage() != null ? cause.getMessage().getBytes(java.nio.charset.StandardCharsets.UTF_8)
                                        : cause.getClass().getName().getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );
        }

        @SuppressWarnings("unchecked")
        KafkaTemplate<K, V> dltTemplate = (KafkaTemplate<K, V>) getKafkaTemplate(dltName, false);
        dltTemplate.send(dltRecord).join();
    }

    public void flushDLTForTopic(String sourceTopic) throws Exception {

        brokerLifecycle.requireStarted();
        TopicConfig cfg = getTopicConfig(sourceTopic);
        String dltName = cfg.dltName();

        if (dltName == null || dltName.isBlank())
            throw new IllegalStateException("No DLT configured for topic: " + sourceTopic);

        flushTopic(dltName);
    }

    public void flushTopic(String topic) throws Exception {
        AdminClient adminClient = brokerLifecycle.getAdminClient();

        // Discover all partitions.
        var description = adminClient
            .describeTopics(java.util.List.of(topic))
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
        return ConfigProvider.buildProducerConfig(brokerLifecycle.getBootstrapServers());
    }

    public Map<String, Object> buildConsumerConfig() {
        return ConfigProvider.buildConsumerConfig(brokerLifecycle.getBootstrapServers());
    }

    public Map<String, Object> buildShareConsumerConfig() {
       return ConfigProvider.buildShareConsumerConfig(brokerLifecycle.getBootstrapServers());
    }

    public Set<String> getTopics() {
        try {
            return brokerLifecycle.getTopics().stream()
                .filter(t -> KafkaConstants.CST_RESERVED_TOPIC_NAMES.stream().noneMatch(t::startsWith))
                .collect(Collectors.toUnmodifiableSet());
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
        String clusterId  = getCfg().uuidID().toString(); // cluster.clusterId().get();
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

    public synchronized DefaultErrorHandler getErrorHandler(String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "Topic name must not be null.");
        final ErrorHandleCacheKey key = new ErrorHandleCacheKey(topicName);

        // Reuse existing handler.
        DefaultErrorHandler handler = errorHandlerCache.get(key);
        if (handler != null)
            return handler;

        // Retrieve source topic configuration.
        TopicConfig cfg = getTopicConfig(topicName);

        // A dedicated DLT must be configured.
        final String dltName = cfg.dltName();

        KafkaTemplate<Object, Object> template = null;
        if (!dltName.isEmpty()) {
            if (topicName.equals(dltName))
                throw new IllegalStateException("Source topic and DLT must be different.");

            if (!getTopicRegistry().containsKey(dltName))
                throw new IllegalStateException("DLT is not registered: " + dltName);

            // Non-transactional producer for DLT recovery.
            template = getKafkaTemplate(dltName, false);
            // To be completed  ... Next release.
            // getKafkaTemplate(dltName, TRANSACTIONAL_ACK_MODES.contains(ackMode));        
        }

        // Use the retry policy of the source topic.
        handler = buildErrorHandler(template, cfg.retryInterval(), cfg.retryAttempts());

        DefaultErrorHandler previous = errorHandlerCache.putIfAbsent(key, handler);
        if (previous != null)
            throw new IllegalStateException("DefaultErrorHandler was already in MAP ???");

        return handler;
    }

    public synchronized ShareConsumerRecordRecoverer getShareConsumerRecordHandler(String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "Topic name must not be null.");
        final ErrorHandleCacheKey key = new ErrorHandleCacheKey(topicName);

        ShareConsumerRecordRecoverer cached = consumerRecordRecovererCache.get(key);
        if (cached != null) {
            return cached;
        }

        ShareConsumerRecordRecoverer recoverer = (record, ex) -> {
            publishToDlt(topicName, record, ex);
            return AcknowledgeType.REJECT;
        };

        ShareConsumerRecordRecoverer previous = consumerRecordRecovererCache.putIfAbsent(key, recoverer);
        if (previous != null) {
            throw new IllegalStateException("ShareConsumerRecordRecoverer was already in MAP ???");
        }

        return recoverer;
    }

    /* Old way of building a ShareConsumerRecordRecoverer with retry policy. To be completed or deleted in a future release.
    public synchronized ShareConsumerRecordRecoverer getShareConsumerRecordHandler(String topicName) {
        brokerLifecycle.requireStarted();
        Objects.requireNonNull(topicName, "Topic name must not be null.");
        final ErrorHandleCacheKey key = new ErrorHandleCacheKey(topicName);

        // Reuse existing handler.
        ShareConsumerRecordRecoverer handler = consumerRecordRecovererCache.get(key);
        if (handler != null)
            return handler;

        // Retrieve source topic configuration.
        TopicConfig cfg = getTopicConfig(topicName);

        // A dedicated DLT must be configured.
        final String dltName = cfg.dltName();

        KafkaTemplate<Object, Object> template = null;
        if (!dltName.isEmpty()) {
            if (topicName.equals(dltName))
                throw new IllegalStateException("Source topic and DLT must be different.");

            if (!getTopicRegistry().containsKey(dltName))
                throw new IllegalStateException("DLT is not registered: " + dltName);

            // Non-transactional producer for DLT recovery.
            template = getKafkaTemplate(dltName, false);
            // To be completed  ... Next release.
            // getKafkaTemplate(dltName, TRANSACTIONAL_ACK_MODES.contains(ackMode));        
        }

        // No DLT configured.
        if (template == null) {
            return (record, ex) -> {
                logger.error("Share Consumer processing failed", ex);
                return AcknowledgeType.REJECT;
            };
        }

        // Use the retry policy of the source topic.
        handler = buildShareConsumerRecordHandler(template, cfg.retryInterval(), cfg.retryAttempts());
        ShareConsumerRecordRecoverer previous = consumerRecordRecovererCache.putIfAbsent(key, handler);
        if (previous != null)
            throw new IllegalStateException("ShareConsumerRecordRecoverer was already in MAP ???");

        return handler;
    } */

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

    private List<GroupLagSummary> calculateConsumerGroupsLag(AdminClient adm) throws Exception {
        // 1. List all groups (universal API listGroups).
        Collection<GroupListing> allGroups =
            adm.listGroups().all().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        List<GroupLagSummary> summaries = new ArrayList<>();

        for (GroupListing group : allGroups) {
            // 2. Filter to keep only groups of type CONSUMER.
            boolean isConsumerGroup = group.type().map(type -> type == GroupType.CONSUMER).orElse(true);
            if (!isConsumerGroup)
                continue;

            String groupId = group.groupId();

            // 3. Retrieve the group's current offsets (where the consumer stands).
            Map<TopicPartition, OffsetAndMetadata> currentOffsets = adm
                .listConsumerGroupOffsets(groupId)
                .partitionsToOffsetAndMetadata()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (currentOffsets.isEmpty()) {
                // STABLE, PREPARING_REBALANCE, COMPLETING_REBALANCE, DEAD, etc.
                // use describeConsumerGroups to get the real status.
                summaries.add(new GroupLagSummary(groupId, 0L, "UNKNOWN"));
                continue;
            }

            // 4. Identify the target partitions to request Log End Offsets (LEO).
            Set<TopicPartition> partitions = currentOffsets.keySet();

            // Prepare the query to obtain the most recent offset (Latest).
            Map<TopicPartition, OffsetSpec> latestSpecs = partitions.stream()
                .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));

            // 5. Retrieve the Log End Offsets (LEO) from the broker.
            Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> endOffsets =
                adm.listOffsets(latestSpecs).all().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            // 6. Calculate the total lag (sum of gaps per partition).
            long totalLag = 0;
            for (TopicPartition tp : partitions) {
                long current = currentOffsets.get(tp).offset();

                // Safety in case the partition disappeared between calls.
                if (endOffsets.containsKey(tp)) {
                    long end = endOffsets.get(tp).offset();
                    // The lag cannot be negative (in theory).
                    totalLag += Math.max(0, end - current);
                }
            }

            // 7. Add to summary (could also include state via describeGroups if needed).
            summaries.add(new GroupLagSummary(groupId, totalLag, "ACTIVE"));
        }
        return summaries;
    }

    private <V, K> ProducerFactory<K, V> buildProducerFactory(TopicConfig cfg, Optional<String> trxID) {
        brokerLifecycle.requireStarted();
        return new DefaultKafkaProducerFactory<>(
            ConfigProvider.buildProducerConfig(brokerLifecycle.getBootstrapServers(), cfg, trxID)
        );
    }

    private <K, V> DefaultErrorHandler buildErrorHandler(KafkaTemplate<K, V> template, 
                                                         long retryInterval, long retryAttempts) {
        if (retryInterval <= 0)
            throw new IllegalArgumentException("Retry interval must be > 0.");
        if (retryAttempts <= 0)
            throw new IllegalArgumentException("Retry attempts must be > 0.");

        DeadLetterPublishingRecoverer recoverer = null;
        if (template != null) {
            // The template's default topic is the DLT.
            recoverer = new DeadLetterPublishingRecoverer(
                    template,
                    (record, ex) -> new TopicPartition(
                        template.getDefaultTopic(),
                        KafkaConstants.CST_PARTITION_DLT
                    )
                );

            // Preserve original record information.
            recoverer.setAppendOriginalHeaders(true);
            recoverer.setRetainExceptionHeader(true);

            // Verify DLT publication.
            recoverer.setFailIfSendResultIsError(true);
            recoverer.setThrowIfNoDestinationReturned(true);
        }  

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

    private <K, V> ShareConsumerRecordRecoverer buildShareConsumerRecordHandler(
        KafkaTemplate<K, V> template, long retryInterval, long retryAttempts) {

        if (retryInterval <= 0)
            throw new IllegalArgumentException("Retry interval must be > 0.");
        if (retryAttempts <= 0)
            throw new IllegalArgumentException("Retry attempts must be > 0.");

        String dltTopic = template.getDefaultTopic();
        if (dltTopic == null || dltTopic.isBlank())
            throw new IllegalArgumentException("DLT topic is required.");

        DeadLetterPublishingRecoverer recoverer =
            new DeadLetterPublishingRecoverer(template, (record, ex) -> new TopicPartition(
                dltTopic,
                KafkaConstants.CST_PARTITION_DLT
            )
        );

        // Preserve original record information.
        recoverer.setAppendOriginalHeaders(true);
        recoverer.setRetainExceptionHeader(true);

        // Verify DLT publication.
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setThrowIfNoDestinationReturned(true);

        // Share Consumer recovery.
        return (record, ex) -> {
            try {
                recoverer.accept(record, ex);
                // DLT publication succeeded.
                return AcknowledgeType.ACCEPT;
            }
            catch (RuntimeException publishFailure) {
                logger.error("Failed to publish record to DLT: topic={}, partition={}, offset={}",
                    record.topic(), record.partition(), record.offset(), publishFailure
                );

            // Make the original record available again.
            return AcknowledgeType.RELEASE;
            }
        };
    }

    private String getUniqueTrxID() {
        return KafkaConstants.CST_TRX_PREFIX + UUID.randomUUID();
    }

    private void close(ConsumerGroupMonitor cgm) {
        try { cgm.stopMonitoring(); } catch (Exception ex) {
            logger.warn("Exception stopping monitor:", ex);
        }
    }
    
    private <K, V> void close(KafkaConsumer<K, V> consumer) {
        try { consumer.wakeup(); } catch (Exception ex) {
            logger.warn("Exception wakingup consumer:", ex);
        }
        try { consumer.close(); } catch (Exception ex) {
            logger.warn("Exception closing consumer:", ex);
        }
    }

    private <K,V> void close(Producer<K, V> producer) {
        try { producer.flush(); } catch (Exception ex) {
            logger.warn("Exception flushing producer:", ex);
        }
        try { producer.close(Duration.ZERO); } catch (Exception ex) {
            logger.warn("Exception closing producer:", ex);
        }
    }
    
    private <K,V> void close(KafkaTemplate<K,V> template) {
        try { template.flush(); } catch (Exception ex) {
            logger.warn("Exception flushing template:", ex);
        }
        try { template.destroy(); } catch (Exception ex) {
            logger.warn("Exception destroying template:", ex);
        }
    }
  
    private <K,V> void close(ConcurrentMessageListenerContainer<K,V> listener) {
        try { listener.stop(); } catch (Exception ex) {
            logger.warn("Exception stopping listener container:", ex);
        }

        if (listener.isRunning()) // Let's the listerner drain messages.
            try { Thread.sleep(KafkaConstants.CST_POLL_DURATION); } catch (InterruptedException ex) {
                logger.warn("Exception waiting listener container:", ex);
            }

            try { listener.destroy(); } catch (Exception ex) {
            logger.warn("Exception destroying listener container:", ex);
        }
    }

    private <K,V> void close(ShareKafkaMessageListenerContainer<K,V> listener) {
        try { listener.stop(); } catch (Exception ex) {
            logger.warn("Exception stopping listener container:", ex);
        }

        if (listener.isRunning()) // Let's the listerner drain messages.
            try { Thread.sleep(KafkaConstants.CST_POLL_DURATION); } catch (InterruptedException ex) {
                logger.warn("Exception waiting listener container:", ex);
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
