package com.mybuilding.notifications.messaging;

import com.mybuilding.notifications.messaging.event.NotificationEmailRequestedEvent;
import com.mybuilding.notifications.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

@Service
public class NotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationConsumer.class);

    private final NotificationService notificationService;

    public NotificationConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = "${app.kafka.topic.notification}")
    public void recevoir(
            @Payload NotificationEmailRequestedEvent event,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset) {

        log.info("[Kafka] Message reçu : eventId={} ticketId={} partition={} offset={}",
                event.eventId(), event.ticketId(), partition, offset);

        String recipient = notificationService.envoyerEmail(event);

        log.info("[Kafka] E-mail envoyé : eventId={} destinataire={}",
                event.eventId(), recipient);
    }
}
