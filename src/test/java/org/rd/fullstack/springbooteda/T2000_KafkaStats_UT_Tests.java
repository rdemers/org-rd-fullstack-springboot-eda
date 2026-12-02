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
package org.rd.fullstack.springbooteda;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.rd.fullstack.springbooteda.config.Application;
import org.rd.fullstack.springbooteda.util.Constants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaConstants;
import org.rd.fullstack.springbooteda.util.kafka.KafkaDashboard;
import org.rd.fullstack.springbooteda.util.kafka.KafkaSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = Application.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("KAFKA toolbox, statistics demo and tests.")
public class T2000_KafkaStats_UT_Tests {
    private static final Logger logger =
        LoggerFactory.getLogger(T2000_KafkaStats_UT_Tests.class);

    @Autowired
    private KafkaSandbox kafkaSandbox;

    @Test
    @Order(1)
    public void kafkaSandboxStatsDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());

        Map<MetricName, ? extends Metric> metrics = kafkaSandbox.getBrokerMetrics();
        assertNotNull(metrics);
        assertFalse(metrics.isEmpty(), "The embedded broker must expose metrics.");
        metrics.forEach((name, metric) ->
            logger.info("Metric: {} = {}.", name.name(), metric.metricValue()));

        // Wait for the result (a thenAccept() callback was never awaited: the test could end first).
        AdminClient adm = kafkaSandbox.getAdminClient();
        Set<String> names = adm.listTopics().names().get(KafkaConstants.CST_ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        logger.info("Topics in Kafka Sandbox: {}.", names);
        assertTrue(names.contains(Constants.CST_TOPIC_KAFKA_REQ),
            "The application topic must exist on the broker.");
    }

    @Test
    @Order(2)
    public void kafkaSandboxDashboardServiceDemoTest() throws Exception {
        assertTrue(kafkaSandbox.isStarted());

        KafkaDashboard kafkaDashboard = kafkaSandbox.getDashboardData();
        assertNotNull(kafkaDashboard);
        assertNotNull(kafkaDashboard.clusterId());
        assertTrue(kafkaDashboard.brokerCount() >= 1, "At least one broker expected.");
        assertTrue(kafkaDashboard.topics().stream()
                       .anyMatch(t -> t.name().equals(Constants.CST_TOPIC_KAFKA_REQ)),
            "The dashboard must list the application topic.");

        logger.info("Cluster ID: {} | Nodes: {} | Controller: {}.",
             kafkaDashboard.clusterId(),
             kafkaDashboard.brokerCount(),
             kafkaDashboard.controllerNode());

        kafkaDashboard.topics().forEach(topic ->
            logger.info("Name: {} | Partitions: {} | Replication Factor: {}.",
                topic.name(), topic.partitions(), topic.replicationFactor()));

        kafkaDashboard.groupLagSummaries().forEach(g -> {
            String lagAlert = g.totalLag() > 100 ? " [!]" : "";
            logger.info("Group ID: {} | Status: {} | Total Lag: {}{}.",
                g.groupId(),
                g.status(),
                g.totalLag(),
                lagAlert);
        });
    }
 }
