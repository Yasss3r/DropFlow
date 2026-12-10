package com.dropwear.order.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import com.dropwear.order.domain.ProcessedEvent;
import com.dropwear.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

class ImportedOrderListenerTest {

    private static final String EVENT_ID = "evt_6cc2845a50c94f6d89ac17c134fe06e0";
    private static final UUID PROCESSED_KEY = UUID.nameUUIDFromBytes(EVENT_ID.getBytes(StandardCharsets.UTF_8));

    /** Message tel que publié par M2, avec un champ inconnu pour vérifier la tolérance. */
    private static final String EXTERNAL_ORDER_IMPORTED = """
            {"eventId":"evt_6cc2845a50c94f6d89ac17c134fe06e0","event":"EXTERNAL_ORDER_IMPORTED","source":"M2",
             "importedOrderId":"1de06f30-30c2-42e2-a1e4-c735b8aa42e6","shopId":"bf688f1a-5c7f-4145-8088-d384166f5e43",
             "platform":"SHOPIFY","externalOrderId":"5847291038742","customerName":"Amine Ben Salah",
             "customerPhone":"+21622123456","customerEmail":"amine.bensalah@example.com",
             "shippingAddress":"12 rue de Marseille 1000","shippingCity":"Tunis","currency":"TND",
             "totalAmount":117.0,"cashOnDelivery":true,"nouveauChamp":"ignoré",
             "lines":[{"sku":"DW-TSHIRT-NOIR-M","productId":"prd_tshirt","supplierId":"sup_1","title":"T-shirt","quantity":2,"unitPrice":29.0}],
             "timestamp":"2026-12-10T09:20:51Z","correlationId":"cor_1de06f3030c242e2a1e4c735b8aa42e6"}
            """;

    private final ProcessedEventRepository repository = mock(ProcessedEventRepository.class);
    private final ImportedOrderListener listener = new ImportedOrderListener(
            new ObjectMapper().registerModule(new JavaTimeModule()).configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false),
            repository);

    @Test
    void recordsANewEventAsProcessed() {
        when(repository.existsById(PROCESSED_KEY)).thenReturn(false);

        listener.onExternalOrderImported(message(EXTERNAL_ORDER_IMPORTED));

        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getEventId()).isEqualTo(PROCESSED_KEY);
        assertThat(saved.getValue().getTopic()).isEqualTo("orders.imported");
    }

    @Test
    void ignoresAnEventDeliveredTwice() {
        when(repository.existsById(PROCESSED_KEY)).thenReturn(true);

        listener.onExternalOrderImported(message(EXTERNAL_ORDER_IMPORTED));

        verify(repository, never()).save(any());
    }

    @Test
    void sendsAnUnreadableMessageToTheDeadLetterQueue() {
        assertThatThrownBy(() -> listener.onExternalOrderImported(message("pas du JSON")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> listener.onExternalOrderImported(message("{\"eventId\":\"evt_1\",\"event\":\"STOCK_LOW_ALERT\"}")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verify(repository, never()).save(any());
    }

    private static Message message(String json) {
        return new Message(json.getBytes(StandardCharsets.UTF_8), new MessageProperties());
    }
}
