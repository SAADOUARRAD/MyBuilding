package com.mybuilding.finances.messaging;

import com.mybuilding.finances.messaging.event.ResidentBalanceFailedEvent;
import com.mybuilding.finances.messaging.event.ResidentBalanceUpdatedEvent;
import com.mybuilding.finances.model.Charge;
import com.mybuilding.finances.model.Payment;
import com.mybuilding.finances.model.PaymentStatus;
import com.mybuilding.finances.model.StatutCharge;
import com.mybuilding.finances.repository.ChargeRepository;
import com.mybuilding.finances.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class PaymentSagaListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentSagaListener.class);

    private final PaymentRepository paymentRepository;
    private final ChargeRepository chargeRepository;

    public PaymentSagaListener(PaymentRepository paymentRepository,
                               ChargeRepository chargeRepository) {
        this.paymentRepository = paymentRepository;
        this.chargeRepository = chargeRepository;
    }

    @KafkaListener(topics = "${app.kafka.topic.resident-balance-updated}")
    @Transactional
    public void onResidentBalanceUpdated(@Payload ResidentBalanceUpdatedEvent event) {
        Payment payment = paymentRepository.findById(event.paymentId()).orElse(null);
        if (payment == null) {
            log.warn("[Saga][Kafka] Paiement introuvable pour confirmation : paymentId={}", event.paymentId());
            return;
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("[Saga][Kafka] Événement ignoré (déjà traité) : paymentId={} status={}",
                    payment.getId(), payment.getStatus());
            return;
        }

        payment.setStatus(PaymentStatus.COMPLETED);
        paymentRepository.save(payment);
        log.info("[Saga][Kafka] Paiement #{} confirmé (COMPLETED) suite à la mise à jour du solde résident #{}",
                payment.getId(), event.residentId());
    }

    @KafkaListener(topics = "${app.kafka.topic.resident-balance-failed}")
    @Transactional
    public void onResidentBalanceFailed(@Payload ResidentBalanceFailedEvent event) {
        Payment payment = paymentRepository.findById(event.paymentId()).orElse(null);
        if (payment == null) {
            log.warn("[Saga][Kafka] Paiement introuvable pour compensation : paymentId={}", event.paymentId());
            return;
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("[Saga][Kafka] Compensation ignorée (déjà traité) : paymentId={} status={}",
                    payment.getId(), payment.getStatus());
            return;
        }

        // Compensation : marquer le paiement FAILED et restaurer la charge
        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(event.reason());
        paymentRepository.save(payment);

        Charge charge = chargeRepository.findById(payment.getChargeId()).orElse(null);
        if (charge != null) {
            BigDecimal nouveauPaye = charge.getMontantPaye().subtract(payment.getMontant());
            if (nouveauPaye.compareTo(BigDecimal.ZERO) < 0) {
                nouveauPaye = BigDecimal.ZERO;
            }
            charge.setMontantPaye(nouveauPaye);
            charge.setStatut(nouveauPaye.compareTo(BigDecimal.ZERO) == 0
                    ? StatutCharge.EMISE
                    : StatutCharge.PARTIELLE);
            chargeRepository.save(charge);
        }

        log.warn("[Saga][Kafka] Compensation exécutée : paiement #{} passé à FAILED (raison={}) et charge #{} restaurée",
                payment.getId(), event.reason(), payment.getChargeId());
    }
}
