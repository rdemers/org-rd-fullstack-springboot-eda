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

import java.util.Map;
import java.util.Objects;

import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;

/**
 * Immutable description of a Kafka topic and its serialization configuration.
 * <p>
 * This record is intentionally NON-generic.
 * Kafka does not use Java generics at runtime; typing is enforced at the
 * producer/listener boundaries, not at the topic definition level.
 */
public record TopicConfig (
        String name,        // Main topic name, required.
        String dltName,     // Dead Letter Topic name, optional.

        int partitions,     // Number of partitions for the topic.
        short replicas,     // Number of replicas for the topic.
      
        long retryAttempts, // Consumer side: number of RETRIES after the first failed delivery
                            // (FixedBackOff semantics: 0 = no retry, 1 = 2 attempts in total).
        long retryInterval, // Consumer side: milliseconds to wait between two delivery attempts.

        Class<? extends Serializer<?>> keySerializer,
        Class<? extends Serializer<?>> valueSerializer,

        Class<? extends Deserializer<?>> keyDeserializer,
        Class<? extends Deserializer<?>> valueDeserializer,

        Map<String, Object> extraProducerProps,
        Map<String, Object> extraConsumerProps) {

    public TopicConfig {
        Objects.requireNonNull(name, "Topic name must not be null.");
        Objects.requireNonNull(dltName, "DLT name must not be null (use empty string for no DLT).");
        if (name.isBlank())
            throw new IllegalArgumentException("Topic name must not be blank.");

        if (isReservedTopicName(name))
            throw new IllegalArgumentException("Topic name is reserved: " + name);

        if (!isValidTopicName(name))
            throw new IllegalArgumentException("Invalid Kafka topic name: " + name);

        // Normalize: a blank DLT name means "no DLT".
        if (dltName.isBlank())
            dltName = KafkaConstants.CST_NO_DLT;

        if (!dltName.isEmpty()) { // If DLT name is provided.
            if (dltName.equals(name))
                throw new IllegalArgumentException("Source topic and DLT must be different: " + name);

            if (isReservedTopicName(dltName))
                throw new IllegalArgumentException("Topic name is reserved: " + dltName);

            if (!isValidTopicName(dltName))
                throw new IllegalArgumentException("Invalid Kafka DLT name: " + dltName);
        }

        if (retryInterval <= 0)
            throw new IllegalArgumentException("Retry interval must be > 0.");

        if (retryAttempts < 0)
            throw new IllegalArgumentException("Retry attempts must be >= 0.");

        if (partitions <= 0)
            throw new IllegalArgumentException("Partitions must be > 0.");

        if (replicas <= 0)
            throw new IllegalArgumentException("Replicas must be > 0.");

        Objects.requireNonNull(keySerializer, "Key serializer must not be null.");
        Objects.requireNonNull(valueSerializer, "Value serializer must not be null.");
        Objects.requireNonNull(keyDeserializer, "Key deserializer must not be null.");
        Objects.requireNonNull(valueDeserializer, "Value deserializer must not be null.");

        extraProducerProps =
            extraProducerProps == null ? Map.of() : Map.copyOf(extraProducerProps);
        extraConsumerProps =
            extraConsumerProps == null ? Map.of() : Map.copyOf(extraConsumerProps);
    }

    public TopicConfig(String name, String dltName, int partitions, short replicas,
            Class<? extends Serializer<?>> keySerializer,
            Class<? extends Serializer<?>> valueSerializer,
            Class<? extends Deserializer<?>> keyDeserializer,
            Class<? extends Deserializer<?>> valueDeserializer) {

        this(name, dltName, partitions, replicas, KafkaConstants.CST_RETRY_ATTEMPTS,
                                                  KafkaConstants.CST_RETRY_INTERVAL, keySerializer, valueSerializer,
             keyDeserializer, valueDeserializer, Map.of(), Map.of());
    }

    public boolean hasExtraProducerProps() {
        return !extraProducerProps.isEmpty();
    }

    public boolean hasExtraConsumerProps() {
        return !extraConsumerProps.isEmpty();
    }

    /** Kafka rules: [a-zA-Z0-9._-], at most 249 characters, and neither "." nor "..". */
    public static boolean isValidTopicName(String topicName) {
        return topicName != null
            && topicName.length() <= 249
            && !topicName.equals(".") && !topicName.equals("..")
            && topicName.matches("[a-zA-Z0-9._-]+");
    }

    public static boolean isReservedTopicName(String topicName) {
        return KafkaConstants.CST_RESERVED_TOPIC_NAMES.stream()
            .anyMatch(reserved -> topicName.startsWith(reserved));
    }
}