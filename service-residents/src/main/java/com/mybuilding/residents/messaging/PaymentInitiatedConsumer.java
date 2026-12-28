package com.mybuilding.residents.messaging;

import com.mybuilding.residents.idempotency.IdempotencyKeyRepository;
import com.mybuilding.residents.idempotency.IdempotencyService;
import com.mybuilding.residents.messaging.event.PaymentInitiatedEvent;
import com.mybuilding.residents.service.ResidentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class PaymentInitiatedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentInitiatedConsumer.class);

    private final ResidentService residentService;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final IdempotencyService idempotencyService;
    private final ResidentBalanceEventPublisher eventPublisher;

    public PaymentInitiatedConsumer(ResidentService residentService,
                                    IdempotencyKeyRepository idempotencyKeyRepository,
                                    IdempotencyService idempotencyService,
                                    ResidentBalanceEventPublisher eventPublisher) {
        this.residentService = residentService;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.idempotencyService = idempotencyService;
        this.eventPublisher = eventPublisher;
    }

    @KafkaListener(topics = "${app.kafka.topic.payment-initiated}")
    public void onPaymentInitiated(@Payload PaymentInitiatedEvent event) {
        log.info("[Saga][Kafka] PaymentInitiatedEvent reçu : paymentId={} residentId={} montant={} eventId={}",
                event.paymentId(), event.residentId(), event.montant(), event.eventId());

        String sagaKey = "SAGA_PAY_" + event.paymentId();
        if (idempotencyKeyRepository.existsById(sagaKey)) {
            log.info("[Saga][Kafka] Paiement #{} déjà appliqué sur le résident (idempotence), événement ignoré",
                    event.paymentId());
            return;
        }

        try {
            BigDecimal delta = event.montant().negate();
            residentService.updateSolde(event.residentId(), delta);
            idempotencyService.register(sagaKey, "SAGA_PAYMENT");

            eventPublisher.publishUpdated(
                    event.paymentId(),
                    event.chargeId(),
                    event.residentId(),
                    delta,
                    event.correlationId()
            );
        } catch (Exception ex) {
            log.warn("[Saga][Kafka] Échec mise à jour solde résident #{} pour paiement #{}: {}",
                    event.residentId(), event.paymentId(), ex.getMessage());
            eventPublisher.publishFailed(
                    event.paymentId(),
                    event.chargeId(),
                    event.residentId(),
                    ex.getMessage(),
                    event.correlationId()
            );
        }
    }
}
