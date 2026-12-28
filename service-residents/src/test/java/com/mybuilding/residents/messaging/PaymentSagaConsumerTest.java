package com.mybuilding.residents.messaging;

import com.mybuilding.residents.messaging.event.PaymentInitiatedEvent;
import com.mybuilding.residents.model.Resident;
import com.mybuilding.residents.model.RoleResident;
import com.mybuilding.residents.repository.ResidentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:residentssaga;DB_CLOSE_DELAY=-1"
})
class PaymentSagaConsumerTest {

    @Autowired
    private PaymentInitiatedConsumer consumer;

    @Autowired
    private ResidentRepository residentRepository;

    @MockBean
    private ResidentBalanceEventPublisher eventPublisher;

    @Test
    void shouldDebitResidentSoldeOnceAndPublishUpdatedEvent() {
        Resident resident = residentRepository.save(
                new Resident("Saga User", "saga.user@mybuilding.ma", "0611223344", RoleResident.PROPRIETAIRE));

        PaymentInitiatedEvent event = new PaymentInitiatedEvent(
                UUID.randomUUID(), 1, Instant.now().toString(), "CORR-1",
                1001L, 10L, resident.getId(), new BigDecimal("150.00")
        );

        consumer.onPaymentInitiated(event);
        // Rejeu du même événement (at-least-once) -> doit être ignoré
        consumer.onPaymentInitiated(event);

        Resident updated = residentRepository.findById(resident.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("-150.00").compareTo(updated.getSolde()));

        verify(eventPublisher, times(1)).publishUpdated(
                eq(1001L), eq(10L), eq(resident.getId()),
                eq(new BigDecimal("-150.00")), eq("CORR-1")
        );
    }

    @Test
    void shouldPublishFailedEventWhenResidentNotFound() {
        PaymentInitiatedEvent event = new PaymentInitiatedEvent(
                UUID.randomUUID(), 1, Instant.now().toString(), "CORR-404",
                1002L, 10L, 99999L, new BigDecimal("100.00")
        );

        consumer.onPaymentInitiated(event);

        verify(eventPublisher, times(1)).publishFailed(
                eq(1002L), eq(10L), eq(99999L),
                contains("99999"), eq("CORR-404")
        );
    }
}
