package com.mybuilding.finances.messaging;

import com.mybuilding.finances.messaging.event.PaymentInitiatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class KafkaPaymentEventPublisher implements PaymentEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaPaymentEventPublisher.class);

    private final KafkaTemplate<String, PaymentInitiatedEvent> kafkaTemplate;
    private final String topicPaymentInitiated;

    public KafkaPaymentEventPublisher(
            KafkaTemplate<String, PaymentInitiatedEvent> kafkaTemplate,
            @Value("${app.kafka.topic.payment-initiated}") String topicPaymentInitiated) {
        this.kafkaTemplate = kafkaTemplate;
        this.topicPaymentInitiated = topicPaymentInitiated;
    }

    @Override
    public void publishPaymentInitiated(Long paymentId, Long chargeId, Long residentId,
                                        BigDecimal montant, String correlationId) {
        PaymentInitiatedEvent event = new PaymentInitiatedEvent(
                UUID.randomUUID(),
                1,
                Instant.now().toString(),
                correlationId,
                paymentId,
                chargeId,
                residentId,
                montant
        );

        String messageKey = paymentId.toString();
        try {
            kafkaTemplate.send(topicPaymentInitiated, messageKey, event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("[Saga][Kafka] Échec publication PaymentInitiatedEvent paymentId={} eventId={} : {}",
                                    paymentId, event.eventId(), ex.getMessage());
                        } else {
                            log.info("[Saga][Kafka] PaymentInitiatedEvent publié : paymentId={} residentId={} partition={} offset={} eventId={}",
                                    paymentId, residentId,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset(),
                                    event.eventId());
                        }
                    });
        } catch (Exception ex) {
            log.error("[Saga][Kafka] Impossible d'envoyer PaymentInitiatedEvent paymentId={} : {}",
                    paymentId, ex.getMessage());
        }
    }
}
