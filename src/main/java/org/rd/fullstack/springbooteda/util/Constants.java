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
package org.rd.fullstack.springbooteda.util;

public class Constants {
    private Constants() {} // No instanciation.

    public static final String  CST_TOPIC_GROUP     = "APP-Topic-Group";
    public static final String  CST_TOPIC_KAFKA_REQ = "APP-Kafka-Requests";
    public static final String  CST_TOPIC_FLINK_REQ = "APP-Flink-requests";
    
    // Not used in this version, but kept for future use.
    //public static final String  CST_LISTENER_PROCESSOR_BRONZE = "request-bronze-processor-v1";
    //public static final String  CST_LISTENER_PROCESSOR_SILVER = "request-silver-processor-v1";
    //public static final String  CST_LISTENER_PROCESSOR_GOLD   = "request-gold-processor-v1";
}