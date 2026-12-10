package com.dropwear.order.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * EXTERNAL_ORDER_IMPORTED, publié par M2 (m2-integration-service) sur RabbitMQ (dropflow.events.topic, clé orders.imported) :
 * une commande de boutique Shopify / WooCommerce, normalisée et dont chaque SKU a été vérifié auprès de M1.
 * Format plat commun à M1 et M2 (eventId « evt_… », event, source, timestamp, correlationId).
 * Chaque ligne porte le productId de M1, nécessaire pour PUT /api/products/{id}/deduct après confirmation.
 */
public record ExternalOrderImportedEvent(String eventId, String event, String source, String importedOrderId,
                                         String shopId, String platform, String externalOrderId, String customerName,
                                         String customerPhone, String customerEmail, String shippingAddress,
                                         String shippingCity, String currency, BigDecimal totalAmount,
                                         boolean cashOnDelivery, List<Line> lines, Instant timestamp, String correlationId) {

    public static final String NAME = "EXTERNAL_ORDER_IMPORTED";

    public record Line(String sku, String productId, String supplierId, String title, int quantity, BigDecimal unitPrice) {
    }
}
