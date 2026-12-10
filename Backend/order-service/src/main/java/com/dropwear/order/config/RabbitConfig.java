package com.dropwear.order.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Côté consommateur (comme Candidat dans l'atelier RabbitMQ du chapitre 7) : M3 déclare sa file avant d'écouter.
 * Déclaration identique à celle de M2 (mêmes arguments de dead-letter) : elle est idempotente, peu importe qui démarre en premier.
 */
@Configuration
public class RabbitConfig {

    public static final String EVENTS_EXCHANGE = "dropflow.events.topic";
    public static final String DEAD_LETTER_EXCHANGE = "dropflow.events.dlx";
    public static final String ORDER_IMPORTED_QUEUE = "m3.orders.imported";
    public static final String ORDER_IMPORTED_DLQ = ORDER_IMPORTED_QUEUE + ".dlq";
    public static final String ORDER_IMPORTED_ROUTING_KEY = "orders.imported";

    @Bean
    TopicExchange dropflowEventsExchange() {
        return ExchangeBuilder.topicExchange(EVENTS_EXCHANGE).durable(true).build();
    }

    @Bean
    DirectExchange dropflowDeadLetterExchange() {
        return ExchangeBuilder.directExchange(DEAD_LETTER_EXCHANGE).durable(true).build();
    }

    /** File durable : les commandes importées attendent si order-service est arrêté ; un message en échec part en DLQ. */
    @Bean
    Queue orderImportedQueue() {
        return QueueBuilder.durable(ORDER_IMPORTED_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ORDER_IMPORTED_DLQ)
                .build();
    }

    @Bean
    Queue orderImportedDeadLetterQueue() {
        return QueueBuilder.durable(ORDER_IMPORTED_DLQ).build();
    }

    @Bean
    Binding orderImportedBinding() {
        return BindingBuilder.bind(orderImportedQueue()).to(dropflowEventsExchange()).with(ORDER_IMPORTED_ROUTING_KEY);
    }

    @Bean
    Binding orderImportedDeadLetterBinding() {
        return BindingBuilder.bind(orderImportedDeadLetterQueue()).to(dropflowDeadLetterExchange()).with(ORDER_IMPORTED_DLQ);
    }

    /**
     * Après les essais (spring.rabbitmq.listener.simple.retry), le message est republié explicitement dans la DLQ,
     * avec la cause en en-têtes (x-exception-message…), puis acquitté — comme M1 et M2.
     */
    @Bean
    MessageRecoverer deadLetterRecoverer(RabbitTemplate rabbitTemplate) {
        return new RepublishMessageRecoverer(rabbitTemplate, DEAD_LETTER_EXCHANGE, ORDER_IMPORTED_DLQ);
    }
}
