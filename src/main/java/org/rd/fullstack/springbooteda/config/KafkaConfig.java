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
package org.rd.fullstack.springbooteda.config;

import org.rd.fullstack.springbooteda.util.Constants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaConstants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.ShareKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultShareConsumerFactory;
import org.springframework.kafka.core.ShareConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.ContainerProperties.AckMode;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ShareConsumerRecordRecoverer;

@Configuration
public class KafkaConfig {

    @Value("${org.rd.fullstack.springbooteda.kafka.sandbox.enabled}")
    private boolean kEnabled;

    @Value("${org.rd.fullstack.springbooteda.kafka.sandbox.clusters}")
    private int clusters;

    @Value("${org.rd.fullstack.springbooteda.kafka.sandbox.cluster-partitions}")
    private short clusterPartitions;

    @Value("${org.rd.fullstack.springbooteda.kafka.sandbox.concurrency}")
    private int concurrency;

    @Bean
    @SuppressWarnings("deprecation")
    KafkaSandbox kafkaSandbox() {
        return KafkaSandbox.builder()
            .clusters(clusters)
            .clusterPartitions(clusterPartitions)
            .addTopic(Constants.CST_TOPIC_KAFKA_REQ, 
                      Constants.CST_TOPIC_KAFKA_REQ+KafkaConstants.CST_TOPIC_DLT_POSTFIX, 
                      KafkaConstants.CST_NBR_TOPICS_PARTITIONS, 
                      (short) 1) // Replicas must be 1 for the sandbox.
            .addTopic(Constants.CST_TOPIC_FLINK_REQ,
                      Constants.CST_TOPIC_FLINK_REQ+KafkaConstants.CST_TOPIC_DLT_POSTFIX,
                      KafkaConstants.CST_NBR_TOPICS_PARTITIONS, 
                      (short) 1) // Replicas must be 1 for the sandbox.
            .concurrency(concurrency)
            .autoStart(kEnabled)
            .build();
    }

    // A KafkaListenerContainerFactory is required 
    // for the @KafkaListener annotation to work in non-shared mode (classic).
    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();

        factory.setConsumerFactory(consumerFactory());
        factory.setConcurrency(kafkaSandbox().getCfg().concurrency());
        factory.getContainerProperties().setAckMode(AckMode.MANUAL_IMMEDIATE);
        factory.setCommonErrorHandler(errorHandler());
        return factory;
    }

    // A ShareKafkaListenerContainerFactory is required 
    // for the @KafkaListener annotation to work in shared mode.
    @Bean
    ShareKafkaListenerContainerFactory<String, String> shareKafkaListenerContainerFactory() {

        ShareKafkaListenerContainerFactory<String, String> factory =
            new ShareKafkaListenerContainerFactory<>(shareConsumerFactory());

        factory.setConcurrency(kafkaSandbox().getCfg().concurrency());
        factory.getContainerProperties().setShareAckMode(
            ContainerProperties.ShareAckMode.MANUAL
        );

        // On listener exception: publish to the DLT of the record's own topic, then REJECT
        // (RELEASE if the DLT publication fails). See KafkaSandbox.getShareConsumerRecordHandler().
        factory.setShareConsumerRecordRecoverer(shareConsumerRecordHandler());
        return factory;
    }

    @Bean
    ConsumerFactory<String, String> consumerFactory() {
        return new DefaultKafkaConsumerFactory<>(
            kafkaSandbox().buildConsumerConfig()
        );
    }

    @Bean
    ShareConsumerFactory<String, String> shareConsumerFactory() {
        return new DefaultShareConsumerFactory<>(
            kafkaSandbox().buildShareConsumerConfig()
        );
    }

    // Retry policy of CST_TOPIC_KAFKA_REQ; the DLT is resolved per record (record.topic()), so this
    // factory-wide handler never routes the failures of another topic to APP-Kafka-Requests-dlt.
    @Bean
    DefaultErrorHandler errorHandler() {
        return kafkaSandbox().getErrorHandler(Constants.CST_TOPIC_KAFKA_REQ);
    }

    @Bean
    ShareConsumerRecordRecoverer shareConsumerRecordHandler() {
        return kafkaSandbox().getShareConsumerRecordHandler(Constants.CST_TOPIC_KAFKA_REQ);
    }

    //
    // EXTRA
    // -----
    // The following is an example of how to configure a producer and/or consumer factory 
    // without using KafkaSandbox.
    // 

    /* Example without using KafkaSandbox.buildProducerConfig() 
       to show how to configure a producer factory.
    @Bean
    Map<String, Object> buildProducerConfig() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,      kafkaSandbox().getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,   StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.ACKS_CONFIG,               KafkaConstants.CST_ACKS_CONFIG);
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.RETRIES_CONFIG,            KafkaConstants.CST_RETRIES_CONFIG);
        props.put(ProducerConfig.RETRY_BACKOFF_MS_CONFIG,   KafkaConstants.CST_RETRY_BACKOFF_MS_CONFIG);
        props.put(ProducerConfig.LINGER_MS_CONFIG,          KafkaConstants.CST_LINGER_MS_CONFIG);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, KafkaConstants.CST_REQUEST_TIMEOUT_MS_CONFIG);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG,       KafkaConstants.CST_MAX_BLOCK_MS_CONFIG);
        return props;
    }
    */

    /* Example without using KafkaSandbox.buildConsumerConfig() 
       to show how to configure a consumer factory.
    @Bean
    Map<String, Object> buildConsumerConfig() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,  kafkaSandbox().getBootstrapServers());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,  KafkaConstants.CST_AUTO_OFFSET_RESET_CONFIG);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, KafkaConstants.CST_ENABLE_AUTO_COMMIT_CONFIG);
        // Read only committed records: the processor publishes via a transactional
        // producer, so the listener must not see uncommitted/aborted messages.
        props.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG,    KafkaConstants.CST_ISOLATION_LEVEL_CONFIG);
        // Bound the batch size: with the optional 500ms per-record latency, a large
        // batch could exceed max.poll.interval.ms and trigger a rebalance.
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG,   KafkaConstants.CST_MAX_POLL_RECORDS);
        // Use String deserializers for both key and value.
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,   StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return props;
    } 
    */
}