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
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.DescribeConsumerGroupsResult;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsResult;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsSpec;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Periodic lag monitor for a set of consumer groups.
 * <p>
 * Obtain instances through {@link KafkaSandbox#getConsumerGroupMonitor()} so that the sandbox
 * can release them on {@link KafkaSandbox#stop()}.
 * <p>
 * <b>Alerts are edge-triggered:</b> a {@link LagAlertEvent} is emitted when a partition's lag
 * goes ABOVE its group threshold, and not again until the lag has come back under (or equal to)
 * the threshold. This avoids an alert storm at every polling cycle.
 * <p>
 * The monitor can be stopped ({@link #stopMonitoring()}) and restarted
 * ({@link #startMonitoring(Collection, long)}). {@link #close()} stops it for good and
 * unregisters it from the sandbox.
 */
public class ConsumerGroupMonitor implements AutoCloseable {
    private static final Logger logger =
        LoggerFactory.getLogger(ConsumerGroupMonitor.class);

    private final KafkaSandbox kafkaSandbox;
    private final Map<String, Long> lagThresholds = new ConcurrentHashMap<>();
    private final Map<String, CopyOnWriteArrayList<Consumer<LagAlertEvent>>> listeners = new ConcurrentHashMap<>();

    // Partitions currently above their threshold (per group), for edge-triggered alerts.
    private final Map<String, Set<TopicPartition>> partitionsInAlert = new ConcurrentHashMap<>();

    // Guarded by "this". A new scheduler is created at each start (a shut down executor cannot be reused).
    private ScheduledExecutorService scheduler;

    ConsumerGroupMonitor(KafkaSandbox sandbox) {
        this.kafkaSandbox = Objects.requireNonNull(sandbox, "KafkaSandbox must not be null.");
    }

    /** Start periodic monitoring of the given consumer
     *  groups with the specified interval (ms).
     */
    public synchronized void startMonitoring(Collection<String> groupIds, long pollIntervalMs) {
        Objects.requireNonNull(groupIds, "groupIds must not be null.");
        if (pollIntervalMs <= 0)
            throw new IllegalArgumentException("pollIntervalMs must be > 0.");

        if (scheduler != null) {
            logger.warn("Monitoring already started.");
            return;
        }

        final List<String> groups = List.copyOf(groupIds);
        partitionsInAlert.clear();

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, KafkaConstants.CST_CONSUMER_GROUP_MONITOR);
            thread.setDaemon(true);
            return thread;
        });

        scheduler.scheduleAtFixedRate(() -> {
            try {
                checkGroups(groups);
            } catch (Exception ex) {
                logger.error("Error during consumer group check:", ex);
            }
        }, 0, pollIntervalMs, TimeUnit.MILLISECONDS);
        logger.debug("ConsumerGroupMonitor started for groups {} with interval {} ms.", groups, pollIntervalMs);
    }

    /** Stops the periodic monitoring. Idempotent; the monitor can be restarted afterwards. */
    public void stopMonitoring() {
        ScheduledExecutorService current;
        synchronized (this) {
            current = scheduler;
            scheduler = null;
        }
        if (current == null)
            return;  // idempotent

        current.shutdownNow();
        try {
            if (!current.awaitTermination(5, TimeUnit.SECONDS)) {
                logger.warn("ConsumerGroupMonitor scheduler did not terminate within timeout.");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while awaiting ConsumerGroupMonitor shutdown.");
        }
        logger.debug("ConsumerGroupMonitor stopped.");
    }

    public synchronized boolean isMonitoring() {
        return scheduler != null;
    }

    /** Stops the monitoring and unregisters this monitor from its sandbox. */
    @Override
    public void close() {
        stopMonitoring();
        kafkaSandbox.unregisterMonitor(this);
    }

    public void setLagThreshold(String groupId, long lagThreshold) {
        lagThresholds.put(groupId, lagThreshold);
    }

    public void addLagAlertListener(String groupId, Consumer<LagAlertEvent> listener) {
        Objects.requireNonNull(listener, "listener must not be null.");
        listeners.computeIfAbsent(groupId, k -> new CopyOnWriteArrayList<>()).add(listener);
    }

    /**
     * Checks every monitored group in exactly two Kafka admin round trips (one
     * {@code describeConsumerGroups}, one batched {@code listConsumerGroupOffsets}) instead of
     * 2*N sequential per-group calls, while still resolving — and failing — each group's own
     * futures independently, so one bad group cannot block the check of the others.
     */
    public void checkGroups(Collection<String> groupIds) {
        if (groupIds.isEmpty())
            return;

        try {
            AdminClient adminClient = kafkaSandbox.getAdminClient();

            DescribeConsumerGroupsResult describeResult = adminClient.describeConsumerGroups(groupIds);
            Map<String, ListConsumerGroupOffsetsSpec> offsetSpecs = groupIds.stream()
                .distinct()
                .collect(Collectors.toMap(groupId -> groupId, groupId -> new ListConsumerGroupOffsetsSpec()));
            ListConsumerGroupOffsetsResult offsetsResult = adminClient.listConsumerGroupOffsets(offsetSpecs);

            for (String groupId : groupIds) {
                try {
                    ConsumerGroupDescription desc = describeResult.describedGroups().get(groupId)
                        .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

                    Map<TopicPartition, Long> committedOffsets = toCommittedOffsets(
                        offsetsResult.partitionsToOffsetAndMetadata(groupId)
                            .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS));

                    ConsumerGroupInfo info = buildConsumerGroupInfo(groupId, desc, committedOffsets);
                    fireAlerts(groupId, info);
                } catch (Exception ex) {
                    logger.error("Failed to fetch info for consumer group: {}, exception:", groupId, ex);
                }
            }
        } catch (Exception ex) {
            logger.error("Failed to batch-fetch consumer group info for groups: {}, exception:", groupIds, ex);
        }
    }

    /** Fetch consumer group info including committed offsets and log end offsets. */
    public ConsumerGroupInfo getConsumerGroupInfo(String groupId) throws Exception {
        ConsumerGroupDescription desc
            = kafkaSandbox.getAdminClient()
                .describeConsumerGroups(List.of(groupId))
                .all()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS).get(groupId);

        Map<TopicPartition, Long> committedOffsets = toCommittedOffsets(
            kafkaSandbox.getAdminClient()
                .listConsumerGroupOffsets(groupId)
                .partitionsToOffsetAndMetadata()
                .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS));

        return buildConsumerGroupInfo(groupId, desc, committedOffsets);
    }

    private void fireAlerts(String groupId, ConsumerGroupInfo info) {
        final long threshold = lagThresholds.getOrDefault(groupId, Long.MAX_VALUE);
        final Set<TopicPartition> inAlert =
            partitionsInAlert.computeIfAbsent(groupId, k -> ConcurrentHashMap.newKeySet());
        final List<Consumer<LagAlertEvent>> groupListeners = listeners.getOrDefault(groupId, new CopyOnWriteArrayList<>());

        info.offsets().forEach((tp, offsetInfo) -> {
            if (offsetInfo.lag() <= threshold) {
                inAlert.remove(tp); // Back to normal: re-arm the alert.
                return;
            }

            if (!inAlert.add(tp))
                return; // Already alerted, still above the threshold.

            logger.warn("Lag alert: group={}, topic={}, partition={}, lag={}.",
                        groupId, tp.topic(), tp.partition(), offsetInfo.lag());

            LagAlertEvent event = new LagAlertEvent(groupId, tp, offsetInfo.lag());
            for (Consumer<LagAlertEvent> listener : groupListeners) {
                try {
                    listener.accept(event);
                } catch (RuntimeException ex) {
                    logger.error("Lag alert listener failed for group {}:", groupId, ex);
                }
            }
        });
    }

    // Null-safe: the admin API may return a null OffsetAndMetadata for a partition without commit.
    private static Map<TopicPartition, Long> toCommittedOffsets(Map<TopicPartition, OffsetAndMetadata> offsets) {
        Map<TopicPartition, Long> committed = new HashMap<>();
        offsets.forEach((tp, om) -> {
            if (om != null)
                committed.put(tp, om.offset());
        });
        return committed;
    }

    private ConsumerGroupInfo buildConsumerGroupInfo(String groupId, ConsumerGroupDescription desc,
            Map<TopicPartition, Long> committedOffsets) throws Exception {

        Map<TopicPartition, Long> logEndOffsets = fetchLogEndOffsets(committedOffsets.keySet());

        Map<TopicPartition, OffsetInfo> offsetsInfo = new HashMap<>();
        committedOffsets.forEach((tp, committed) -> {
            long logEnd = logEndOffsets.getOrDefault(tp, committed);
            offsetsInfo.put(tp, new OffsetInfo(committed, logEnd, Math.max(logEnd - committed, 0)));
        });

        List<MemberInfo> members = desc.members().stream()
                                       .map(m ->
                                            new MemberInfo(m.consumerId(), m.clientId(),
                                            new ArrayList<>(m.assignment().topicPartitions())))
                                       .toList();

        return new ConsumerGroupInfo(groupId, desc.groupState().toString(), members, offsetsInfo);
    }

    private Map<TopicPartition, Long> fetchLogEndOffsets(Set<TopicPartition> partitions) throws Exception {
        if (partitions.isEmpty())
            return Map.of();

        Map<TopicPartition, OffsetSpec> request =
            partitions.stream()
                .collect(Collectors
                .toMap(tp -> tp, tp -> OffsetSpec.latest()));

        Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> offsets =
                kafkaSandbox.getAdminClient().listOffsets(request).all()
                    .get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        return offsets.entrySet()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().offset()));
    }
}
