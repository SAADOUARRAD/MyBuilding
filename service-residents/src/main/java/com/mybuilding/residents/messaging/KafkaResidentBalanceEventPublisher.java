package com.mybuilding.residents.messaging;

import com.mybuilding.residents.messaging.event.ResidentBalanceFailedEvent;
import com.mybuilding.residents.messaging.event.ResidentBalanceUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class KafkaResidentBalanceEventPublisher implements ResidentBalanceEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaResidentBalanceEventPublisher.class);

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String topicUpdated;
    private final String topicFailed;

    public KafkaResidentBalanceEventPublisher(
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${app.kafka.topic.resident-balance-updated}") String topicUpdated,
            @Value("${app.kafka.topic.resident-balance-failed}") String topicFailed) {
        this.kafkaTemplate = kafkaTemplate;
        this.topicUpdated = topicUpdated;
        this.topicFailed = topicFailed;
    }

    @Override
    public void publishUpdated(Long paymentId, Long chargeId, Long residentId,
                               BigDecimal delta, String correlationId) {
        ResidentBalanceUpdatedEvent event = new ResidentBalanceUpdatedEvent(
                UUID.randomUUID(),
                1,
                Instant.now().toString(),
                correlationId,
                paymentId,
                chargeId,
                residentId,
                delta
        );

        try {
            kafkaTemplate.send(topicUpdated, paymentId.toString(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("[Saga][Kafka] Échec publication ResidentBalanceUpdatedEvent paymentId={} : {}",
                                    paymentId, ex.getMessage());
                        } else {
                            log.info("[Saga][Kafka] ResidentBalanceUpdatedEvent publié : paymentId={} residentId={} partition={} offset={}",
                                    paymentId, residentId,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception ex) {
            log.error("[Saga][Kafka] Impossible d'envoyer ResidentBalanceUpdatedEvent paymentId={} : {}",
                    paymentId, ex.getMessage());
        }
    }

    @Override
    public void publishFailed(Long paymentId, Long chargeId, Long residentId,
                              String reason, String correlationId) {
        ResidentBalanceFailedEvent event = new ResidentBalanceFailedEvent(
                UUID.randomUUID(),
                1,
                Instant.now().toString(),
                correlationId,
                paymentId,
                chargeId,
                residentId,
                reason
        );

        try {
            kafkaTemplate.send(topicFailed, paymentId.toString(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("[Saga][Kafka] Échec publication ResidentBalanceFailedEvent paymentId={} : {}",
                                    paymentId, ex.getMessage());
                        } else {
                            log.warn("[Saga][Kafka] ResidentBalanceFailedEvent publié : paymentId={} residentId={} reason={}",
                                    paymentId, residentId, reason);
                        }
                    });
        } catch (Exception ex) {
            log.error("[Saga][Kafka] Impossible d'envoyer ResidentBalanceFailedEvent paymentId={} : {}",
                    paymentId, ex.getMessage());
        }
    }
}
