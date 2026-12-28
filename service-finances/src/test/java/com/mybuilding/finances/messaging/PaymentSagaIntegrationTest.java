package com.mybuilding.finances.messaging;

import com.mybuilding.finances.messaging.event.ResidentBalanceFailedEvent;
import com.mybuilding.finances.messaging.event.ResidentBalanceUpdatedEvent;
import com.mybuilding.finances.model.*;
import com.mybuilding.finances.repository.ChargeRepository;
import com.mybuilding.finances.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:financessaga;DB_CLOSE_DELAY=-1"
})
class PaymentSagaIntegrationTest {

    @Autowired
    private PaymentSagaListener sagaListener;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private ChargeRepository chargeRepository;

    @Test
    void shouldCompletePaymentWhenResidentBalanceUpdated() {
        Charge charge = chargeRepository.save(new Charge(10L, "2026-12", new BigDecimal("500.00")));
        charge.setMontantPaye(new BigDecimal("200.00"));
        charge.setStatut(StatutCharge.PARTIELLE);
        charge = chargeRepository.save(charge);

        Payment payment = new Payment(charge.getId(), LocalDate.now(), new BigDecimal("200.00"), MoyenPaiement.VIREMENT);
        payment.setStatus(PaymentStatus.PENDING);
        payment = paymentRepository.save(payment);

        sagaListener.onResidentBalanceUpdated(new ResidentBalanceUpdatedEvent(
                UUID.randomUUID(), 1, Instant.now().toString(), "SAGA-OK-1",
                payment.getId(), charge.getId(), 1L, new BigDecimal("-200.00")
        ));

        Payment updated = paymentRepository.findById(payment.getId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, updated.getStatus());
        assertNull(updated.getFailureReason());
    }

    @Test
    void shouldCompensatePaymentAndChargeWhenResidentBalanceFailed() {
        Charge charge = chargeRepository.save(new Charge(11L, "2026-12", new BigDecimal("500.00")));
        charge.setMontantPaye(new BigDecimal("500.00"));
        charge.setStatut(StatutCharge.PAYEE);
        charge = chargeRepository.save(charge);

        Payment payment = new Payment(charge.getId(), LocalDate.now(), new BigDecimal("500.00"), MoyenPaiement.CARTE);
        payment.setStatus(PaymentStatus.PENDING);
        payment = paymentRepository.save(payment);

        sagaListener.onResidentBalanceFailed(new ResidentBalanceFailedEvent(
                UUID.randomUUID(), 1, Instant.now().toString(), "SAGA-FAIL-1",
                payment.getId(), charge.getId(), 999L, "Résident introuvable"
        ));

        Payment failed = paymentRepository.findById(payment.getId()).orElseThrow();
        assertEquals(PaymentStatus.FAILED, failed.getStatus());
        assertEquals("Résident introuvable", failed.getFailureReason());

        Charge compensatedCharge = chargeRepository.findById(charge.getId()).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(compensatedCharge.getMontantPaye()));
        assertEquals(StatutCharge.EMISE, compensatedCharge.getStatut());
    }
}
