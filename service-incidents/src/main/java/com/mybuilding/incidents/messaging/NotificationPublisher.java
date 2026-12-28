package com.mybuilding.incidents.messaging;

import com.mybuilding.incidents.messaging.event.NotificationEmailRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
public class NotificationPublisher {

    private static final Logger log = LoggerFactory.getLogger(NotificationPublisher.class);

    private final KafkaTemplate<String, NotificationEmailRequestedEvent> kafkaTemplate;
    private final String topicNotification;

    public NotificationPublisher(
            KafkaTemplate<String, NotificationEmailRequestedEvent> kafkaTemplate,
            @Value("${app.kafka.topic.notification}") String topicNotification) {
        this.kafkaTemplate = kafkaTemplate;
        this.topicNotification = topicNotification;
    }

    /* Cette méthode est appelée APRÈS le commit de la transaction locale (via TransactionSynchronizationManager.afterCommit()). */
    public void envoyer(Long ticketId, String correlationId,
                        String email, String sujet, String contenu) {
        NotificationEmailRequestedEvent event = new NotificationEmailRequestedEvent(
                UUID.randomUUID(),
                1,
                Instant.now().toString(),
                correlationId,
                ticketId,
                email,
                sujet,
                contenu
        );

        // La clé Kafka est ticketId.toString() -> tous les événements d'un même ticket vont dans la même partition où l'ordre est garanti
        String messageKey = ticketId.toString();

        try {
            kafkaTemplate.send(topicNotification, messageKey, event)
                    .whenComplete((result, ex) -> {
                        // Si Kafka est indisponible au moment du commit, l'événement est perdu. Cette limite sera résolue par le pattern Transactional Outbox au jalon V8.
                        if (ex != null) {
                            log.error("[Kafka] Échec de publication de l'événement notification pour ticketId={} eventId={} : {}",
                                    ticketId, event.eventId(), ex.getMessage());
                        } else {
                            log.info("[Kafka] Événement notification publié : ticketId={} partition={} offset={} eventId={}",
                                    ticketId,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset(),
                                    event.eventId());
                        }
                    });
        } catch (Exception ex) {
            log.error("[Kafka] Impossible d'envoyer l'événement notification pour ticketId={} eventId={} : {}",
                    ticketId, event.eventId(), ex.getMessage());
        }
    }
}
