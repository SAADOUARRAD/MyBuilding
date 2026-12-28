package com.mybuilding.finances.messaging.event;

import java.util.UUID;

public record ResidentBalanceFailedEvent(
        UUID eventId,
        int eventVersion,
        String occurredAt,
        String correlationId,
        Long paymentId,
        Long chargeId,
        Long residentId,
        String reason
) {
}
