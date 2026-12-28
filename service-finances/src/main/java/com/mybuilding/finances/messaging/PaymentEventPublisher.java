package com.mybuilding.finances.messaging;

import java.math.BigDecimal;

public interface PaymentEventPublisher {
    void publishPaymentInitiated(Long paymentId, Long chargeId, Long residentId,
                                 BigDecimal montant, String correlationId);
}
