package com.mybuilding.residents.messaging.event;

import java.math.BigDecimal;
import java.util.UUID;

public record ResidentBalanceUpdatedEvent(
        UUID eventId,
        int eventVersion,
        String occurredAt,
        String correlationId,
        Long paymentId,
        Long chargeId,
        Long residentId,
        BigDecimal delta
) {
}
