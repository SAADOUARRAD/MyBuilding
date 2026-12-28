package com.mybuilding.finances.service.impl;

import com.mybuilding.finances.dto.PaymentRequestDTO;
import com.mybuilding.finances.dto.PaymentResponseDTO;
import com.mybuilding.finances.feignClient.ApartmentDTO;
import com.mybuilding.finances.idempotency.IdempotencyService;
import com.mybuilding.finances.mapper.FinanceMapper;
import com.mybuilding.finances.messaging.PaymentEventPublisher;
import com.mybuilding.finances.model.Charge;
import com.mybuilding.finances.model.Payment;
import com.mybuilding.finances.model.PaymentStatus;
import com.mybuilding.finances.model.StatutCharge;
import com.mybuilding.finances.repository.ChargeRepository;
import com.mybuilding.finances.repository.PaymentRepository;
import com.mybuilding.finances.service.PaymentService;
import com.mybuilding.finances.service.ResidentsServiceClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional
public class PaymentServiceImpl implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

    private final PaymentRepository paymentRepository;
    private final ChargeRepository chargeRepository;
    private final FinanceMapper financeMapper;
    private final ResidentsServiceClient residentsServiceClient;
    private final IdempotencyService idempotencyService;
    private final PaymentEventPublisher paymentEventPublisher;

    public PaymentServiceImpl(PaymentRepository paymentRepository,
                              ChargeRepository chargeRepository,
                              FinanceMapper financeMapper,
                              ResidentsServiceClient residentsServiceClient,
                              IdempotencyService idempotencyService,
                              PaymentEventPublisher paymentEventPublisher) {
        this.paymentRepository = paymentRepository;
        this.chargeRepository = chargeRepository;
        this.financeMapper = financeMapper;
        this.residentsServiceClient = residentsServiceClient;
        this.idempotencyService = idempotencyService;
        this.paymentEventPublisher = paymentEventPublisher;
    }

    @Override
    public PaymentResponseDTO recordPayment(PaymentRequestDTO dto) {
        return recordPayment(dto, null);
    }

    @Override
    public PaymentResponseDTO recordPayment(PaymentRequestDTO dto, String idempotencyKey) {
        idempotencyService.ensureNotProcessed(idempotencyKey);

        Charge charge = chargeRepository.findById(dto.getChargeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Charge introuvable : id=" + dto.getChargeId() + " (RM-PAY-01)"));

        if (charge.getStatut() == StatutCharge.PAYEE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Une charge déjà PAYEE ne peut plus recevoir de paiement (RM-PAY-06)");
        }

        BigDecimal resteAPayer = charge.getMontant().subtract(charge.getMontantPaye());

        if (dto.getMontant().compareTo(resteAPayer) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le montant du paiement (" + dto.getMontant() + ") dépasse le restant dû (" + resteAPayer + ") (RM-PAY-03)");
        }

        BigDecimal nouveauTotalPaye = charge.getMontantPaye().add(dto.getMontant());
        charge.setMontantPaye(nouveauTotalPaye);

        if (nouveauTotalPaye.compareTo(charge.getMontant()) == 0) {
            charge.setStatut(StatutCharge.PAYEE);
        } else {
            charge.setStatut(StatutCharge.PARTIELLE);
        }
        chargeRepository.save(charge);

        ApartmentDTO apartment = residentsServiceClient.getApartmentById(charge.getApartmentId());
        Long residentId = (apartment != null && !ResidentsServiceClient.isFallbackApartment(apartment))
                ? apartment.getResidentId()
                : null;

        Payment payment = financeMapper.toEntity(dto);
        payment.setStatus(residentId != null ? PaymentStatus.PENDING : PaymentStatus.COMPLETED);
        Payment saved = paymentRepository.save(payment);
        idempotencyService.register(idempotencyKey, "PAYMENT");

        // --- Saga chorégraphiée (Kafka) : publication après commit de la transaction locale ---
        if (residentId != null) {
            final Long paymentId = saved.getId();
            final Long chargeId = charge.getId();
            final BigDecimal montant = dto.getMontant();
            afterCommit(() -> paymentEventPublisher.publishPaymentInitiated(
                    paymentId, chargeId, residentId, montant, idempotencyKey));
        }

        return financeMapper.toResponseDTO(saved);
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentResponseDTO> getAll() {
        return paymentRepository.findAll().stream()
                .map(financeMapper::toResponseDTO)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentResponseDTO getById(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable avec l'id : " + id));
        return financeMapper.toResponseDTO(payment);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentResponseDTO> getByChargeId(Long chargeId) {
        return paymentRepository.findByChargeId(chargeId).stream()
                .map(financeMapper::toResponseDTO)
                .toList();
    }
}
