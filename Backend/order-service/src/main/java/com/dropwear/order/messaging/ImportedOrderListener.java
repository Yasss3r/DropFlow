package com.dropwear.order.messaging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.dropwear.order.config.RabbitConfig;
import com.dropwear.order.domain.ProcessedEvent;
import com.dropwear.order.events.ExternalOrderImportedEvent;
import com.dropwear.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Consommateur RabbitMQ de EXTERNAL_ORDER_IMPORTED (M2 → M3), sans appel REST entre les deux services.
 * Idempotent : un eventId déjà présent dans processed_events est ignoré (RabbitMQ livre « au moins une fois »).
 * Un message illisible part directement en DLQ (m3.orders.imported.dlq), sans nouvelle tentative.
 */
@Component
public class ImportedOrderListener {

    private static final Logger log = LoggerFactory.getLogger(ImportedOrderListener.class);

    private final ObjectMapper objectMapper;
    private final ProcessedEventRepository processedEventRepository;

    public ImportedOrderListener(ObjectMapper objectMapper, ProcessedEventRepository processedEventRepository) {
        this.objectMapper = objectMapper;
        this.processedEventRepository = processedEventRepository;
    }

    @RabbitListener(queues = RabbitConfig.ORDER_IMPORTED_QUEUE)
    @Transactional
    public void onExternalOrderImported(Message message) {
        ExternalOrderImportedEvent order = read(message);

        // processed_events a une clé UUID ; les eventId de M1/M2 sont « evt_… » : UUID déterministe dérivé de l'eventId.
        UUID processedKey = UUID.nameUUIDFromBytes(order.eventId().getBytes(StandardCharsets.UTF_8));
        if (processedEventRepository.existsById(processedKey)) {
            log.info("event=duplicate_ignored type={} eventId={}", order.event(), order.eventId());
            return;
        }

        log.info("===========================================");
        log.info("  NOUVELLE COMMANDE IMPORTÉE ({})", order.platform());
        log.info("===========================================");
        log.info("  Boutique {} · commande externe {}", order.shopId(), order.externalOrderId());
        log.info("  Client : {} · {} · {}", order.customerName(), order.customerPhone(), order.shippingCity());
        order.lines().forEach(line -> log.info("  - {} × {} [{}] ({} {})",
                line.quantity(), line.sku(), line.productId(), line.unitPrice(), order.currency()));
        log.info("  Total : {} {} · {}", order.totalAmount(), order.currency(),
                order.cashOnDelivery() ? "paiement à la livraison" : "payée");
        log.info("  → à placer dans la file d'appels du call center pour confirmation (correlationId {})", order.correlationId());
        log.info("===========================================");
        // TODO M3 : créer la commande (EN_ATTENTE_CONFIRMATION) et l'appel de confirmation ;
        //           après confirmation, PUT /api/products/{productId}/deduct sur M1 pour chaque ligne.

        ProcessedEvent processed = new ProcessedEvent();
        processed.setEventId(processedKey);
        processed.setTopic(RabbitConfig.ORDER_IMPORTED_ROUTING_KEY);
        processed.setProcessedAt(Instant.now());
        processedEventRepository.save(processed);
    }

    private ExternalOrderImportedEvent read(Message message) {
        try {
            ExternalOrderImportedEvent event = objectMapper.readValue(message.getBody(), ExternalOrderImportedEvent.class);
            if (event.eventId() == null || !ExternalOrderImportedEvent.NAME.equals(event.event()) || event.lines() == null) {
                throw new AmqpRejectAndDontRequeueException("Message EXTERNAL_ORDER_IMPORTED incomplet ou d'un autre type");
            }
            return event;
        } catch (IOException e) {
            throw new AmqpRejectAndDontRequeueException("Message EXTERNAL_ORDER_IMPORTED illisible", e);
        }
    }
}
