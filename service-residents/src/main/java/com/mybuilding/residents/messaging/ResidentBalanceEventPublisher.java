package com.mybuilding.residents.messaging;

import java.math.BigDecimal;

public interface ResidentBalanceEventPublisher {
    void publishUpdated(Long paymentId, Long chargeId, Long residentId,
                        BigDecimal delta, String correlationId);

    void publishFailed(Long paymentId, Long chargeId, Long residentId,
                       String reason, String correlationId);
}
