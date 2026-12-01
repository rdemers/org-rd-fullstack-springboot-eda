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

import java.util.List;

public class KafkaConstants {
    private KafkaConstants() {} // No instanciation.

    public static final String  CST_NONE = "<none>";

    public static final String  CST_TOPIC_GROUP     = "APP-Topic-Group";
    public static final String  CST_TOPIC_KAFKA_REQ = "APP-Kafka-Requests";
    public static final String  CST_TOPIC_FLINK_REQ = "APP-Flink-requests";
    // Carries the failure cause on records the Flink sink routes to the Dead Letter Topic.
    public static final String  CST_HEADER_FLINK_DLT_CAUSE = "flink-dlt-cause";

    // Explicit @KafkaListener id so the container can be looked up in the
    // KafkaListenerEndpointRegistry to be paused/resumed at runtime.
    public static final String  CST_LISTENER_PROCESSOR = "request-business-processor-v1";

    // Explicit @KafkaListener id so the container can be looked up in the
    // KafkaListenerEndpointRegistry to be paused/resumed at runtime.

    // Not used in this version, but kept for future use.
    //public static final String  CST_LISTENER_PROCESSOR_BRONZE = "request-bronze-processor-v1";
    //public static final String  CST_LISTENER_PROCESSOR_SILVER = "request-silver-processor-v1";
    //public static final String  CST_LISTENER_PROCESSOR_GOLD   = "request-gold-processor-v1";

    public static final int    CST_NBR_CLUSTERS_DEFAULT            = 1;   // NEVER change this value for this version.
    public static final int    CST_NBR_CLUSTERS_PARTITIONS_DEFAULT = 128; // Kafka cluster partitions.
    public static final int    CST_NBR_CONCURRENCY_DEFAULT         = 3;   // Specify the container concurrency.

    public static final int    CST_NBR_TOPICS_PARTITIONS = 8;     // Topic partitions.
    public static final short  CST_NBR_TOPICS_REPLICAS   = 1;     // Topic replicas.

    public static final int    CST_MAX_POLL_RECORDS = 10; // Max records per poll (bounds batch vs. max.poll.interval.ms).

    public static final long   CST_RETRY_INTERVAL = 250;  // Retry interval in milliseconds.
    public static final long   CST_RETRY_ATTEMPTS = 1;    // Number of consumer retries (1 retry = 2 attempts total, 0 = no retry).
    public static final long   CST_POLL_DURATION  = 500;  // Poll duration in milliseconds.

    public static final String CST_NO_DLT = "";           // Means no Dead Letter Topic.

    public static final String  CST_TRX_PREFIX                     = "ks-trx-";
    public static final String  CST_TRX_NO_TRX_POSTFIX             = ":notrx";
    public static final String  CST_TRX_TRX_POSTFIX                = ":trx";
    public static final String  CST_SEPARATOR                      = "-";
    public static final String  CST_TOPIC_DLT_POSTFIX              = "-dlt";
    public static final String  CST_ACKS_CONFIG                    = "all";
    public static final String  CST_AUTO_OFFSET_RESET_CONFIG       = "earliest";
    public static final String  CST_SHARE_AUTO_OFFSET_RESET_CONFIG = "share.auto.offset.reset";
    public static final String  CST_ISOLATION_LEVEL_CONFIG         = "read_committed";
    public static final boolean CST_ENABLE_AUTO_COMMIT_CONFIG      = false;

    public static final int CST_PARTITION_DLT             = -1; // Means kafka choice.    
    public static final int CST_LINGER_MS_CONFIG          = 1;
    public static final int CST_MAX_BLOCK_MS_CONFIG       = 5000;
    public static final int CST_REQUEST_TIMEOUT_MS_CONFIG = 2000;
    public static final int CST_RETRIES_CONFIG            = 5;
    public static final int CST_RETRY_BACKOFF_MS_CONFIG   = 100;

    public static final int CST_ADMIN_CLOSE_TIMEOUT_SECONDS = 5;
    public static final int CST_ADMIN_TIMEOUT_SECONDS       = 10; // Bound for blocking AdminClient futures.

    // The broker accepts a share-group config change before the share coordinator applies it.
    // Grace delay used by KafkaSandbox.configureShareGroupOffsetReset() (EmbeddedKafkaKraftBroker workaround).
    public static final int CST_SHARE_GROUP_CONFIG_PROPAGATION_MS = 2000;

    // Embedded broker retention. Kafka default (7 days): a shorter value silently purges
    // the DLTs read by the conciliation while the application is running.
    public static final int CST_EMBEDDED_LOG_RETENTION_HOURS = 168;

    public static final String CST_CONSUMER_GROUP_MONITOR = "consumer-group-monitor";

    public static final List<String> CST_RESERVED_TOPIC_NAMES = List.of(
        "__cluster_metadata", // Kraft internal topic.
        "__consumer_offsets",
        "__share_group_state",
        "__transaction_state",
        "_schemas"
    );
}
