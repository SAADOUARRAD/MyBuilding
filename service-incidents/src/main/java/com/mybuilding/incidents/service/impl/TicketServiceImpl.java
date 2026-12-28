package com.mybuilding.incidents.service.impl;

import com.mybuilding.incidents.dto.TicketRequestDTO;
import com.mybuilding.incidents.dto.TicketResponseDTO;
import com.mybuilding.incidents.dto.TicketResponseFullDTO;
import com.mybuilding.incidents.feignClient.ApartmentDTO;
import com.mybuilding.incidents.feignClient.ResidentDTO;
import com.mybuilding.incidents.idempotency.IdempotencyService;
import com.mybuilding.incidents.service.ResidentsServiceClient;
import com.mybuilding.incidents.messaging.NotificationPublisher;
import com.mybuilding.incidents.mapper.IncidentMapper;
import com.mybuilding.incidents.model.StatutTicket;
import com.mybuilding.incidents.model.Ticket;
import com.mybuilding.incidents.repository.TicketRepository;
import com.mybuilding.incidents.service.TicketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@Transactional
public class TicketServiceImpl implements TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketServiceImpl.class);

    private final TicketRepository ticketRepository;
    private final IncidentMapper incidentMapper;
    private final ResidentsServiceClient residentsServiceClient;
    private final NotificationPublisher notificationPublisher;
    private final IdempotencyService idempotencyService;

    public TicketServiceImpl(TicketRepository ticketRepository,
                             IncidentMapper incidentMapper,
                             ResidentsServiceClient residentsServiceClient,
                             NotificationPublisher notificationPublisher,
                             IdempotencyService idempotencyService) {
        this.ticketRepository = ticketRepository;
        this.incidentMapper = incidentMapper;
        this.residentsServiceClient = residentsServiceClient;
        this.notificationPublisher = notificationPublisher;
        this.idempotencyService = idempotencyService;
    }

    @Override
    public TicketResponseDTO create(TicketRequestDTO dto) {
        return create(dto, null);
    }

    @Override
    public TicketResponseDTO create(TicketRequestDTO dto, String idempotencyKey) {
        idempotencyService.ensureNotProcessed(idempotencyKey);

        // --- Jalon V4 & V6 : Validation distante avec Résilience (404 propagé, fallback => 503) ---
        ApartmentDTO apartment = residentsServiceClient.getApartmentById(dto.getApartmentId());
        if (ResidentsServiceClient.isFallbackApartment(apartment)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Service Résidents temporairement indisponible : validation de l'appartement impossible");
        }

        String recipientEmail = null;
        if (apartment.getResidentId() != null) {
            ResidentDTO resident = residentsServiceClient.getResidentById(apartment.getResidentId());
            if (!ResidentsServiceClient.isFallbackResident(resident)) {
                recipientEmail = resident.getEmail();
            }
        }

        Ticket ticket = incidentMapper.toEntity(dto);
        Ticket saved = ticketRepository.save(ticket);
        idempotencyService.register(idempotencyKey, "TICKET");

        // Données de notification préparées avant afterCommit (accès aux données du ticket et du résident)
        final Long ticketId = saved.getId();
        final String correlationId = idempotencyKey;
        final String emailDestinataire = recipientEmail;
        final String emailSujet = "Nouvel incident #" + saved.getId();
        final String emailContenu = """
                Un nouvel incident a été créé.
                Ticket : %d
                Appartement : %d
                Priorité : %s
                Description : %s
                """.formatted(
                saved.getId(),
                saved.getApartmentId(),
                saved.getPriorite().name(),
                saved.getDescription()
        );

        // Exécuté APRÈS le commit de la transaction locale.
        // Si Kafka est indisponible après le commit, l'événement est perdu (résolu par Outbox au jalon V8).
        afterCommit(() -> notificationPublisher.envoyer(
                ticketId, correlationId, emailDestinataire, emailSujet, emailContenu));
        return incidentMapper.toResponseDTO(saved);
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
    public List<TicketResponseDTO> getAll() {
        return ticketRepository.findAll().stream()
                .map(incidentMapper::toResponseDTO)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TicketResponseDTO getById(Long id) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket introuvable avec l'id : " + id));
        return incidentMapper.toResponseDTO(ticket);
    }

    @Override
    @Transactional(readOnly = true)
    public TicketResponseFullDTO getTicketFullById(Long id) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket introuvable avec l'id : " + id));

        TicketResponseFullDTO fullDto = new TicketResponseFullDTO();
        fullDto.setId(ticket.getId());
        fullDto.setApartmentId(ticket.getApartmentId());
        fullDto.setDescription(ticket.getDescription());
        fullDto.setPriorite(ticket.getPriorite());
        fullDto.setStatut(ticket.getStatut());

        // Récupération distante avec Résilience (CircuitBreaker & Fallback)
        try {
            ApartmentDTO apartment = residentsServiceClient.getApartmentById(ticket.getApartmentId());
            if (apartment != null) {
                fullDto.setApartmentNumero(apartment.getNumero());
                fullDto.setEtage(apartment.getEtage());
                fullDto.setSuperficie(apartment.getSuperficie());
                fullDto.setResidentId(apartment.getResidentId());

                if (apartment.getResidentId() != null) {
                    ResidentDTO resident = residentsServiceClient.getResidentById(apartment.getResidentId());
                    if (resident != null) {
                        fullDto.setResidentNom(resident.getNom());
                        fullDto.setResidentEmail(resident.getEmail());
                        fullDto.setResidentTelephone(resident.getTelephone());
                        fullDto.setResidentRole(resident.getRole());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Dégradation lors de l'enrichissement du ticket #{}: {}", id, e.getMessage());
        }

        return fullDto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TicketResponseDTO> getByApartmentId(Long apartmentId) {
        return ticketRepository.findByApartmentId(apartmentId).stream()
                .map(incidentMapper::toResponseDTO)
                .toList();
    }

    @Override
    public TicketResponseDTO updateStatus(Long id, StatutTicket newStatus) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket introuvable avec l'id : " + id));

        if (ticket.getStatut() == StatutTicket.RESOLU) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Un ticket RESOLU ne peut plus être modifié (RM-TIC-02)");
        }
        if (ticket.getStatut() == StatutTicket.ANNULE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Un ticket ANNULE ne peut plus être repris (RM-TIC-03)");
        }

        ticket.setStatut(newStatus);
        Ticket updated = ticketRepository.save(ticket);
        return incidentMapper.toResponseDTO(updated);
    }

    @Override
    public void delete(Long id) {
        if (!ticketRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket introuvable avec l'id : " + id);
        }
        ticketRepository.deleteById(id);
    }
}
