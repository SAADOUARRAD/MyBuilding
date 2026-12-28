package com.mybuilding.notifications.service;

import com.mybuilding.notifications.messaging.event.NotificationEmailRequestedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class NotificationService {

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String defaultRecipient;
    private final AtomicReference<NotificationRecord> lastNotification = new AtomicReference<>();

    public NotificationService(
            JavaMailSender mailSender,
            @Value("${mybuilding.notification.from:noreply@mybuilding.local}") String fromAddress,
            @Value("${mybuilding.notification.default-recipient}") String defaultRecipient) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.defaultRecipient = defaultRecipient;
    }

    public String envoyerEmail(NotificationEmailRequestedEvent event) {
        String recipient = event.email() == null || event.email().isBlank()
                ? defaultRecipient
                : event.email();

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject(event.sujet());
        message.setText(event.contenu());
        mailSender.send(message);

        lastNotification.set(new NotificationRecord(
                event.ticketId(),
                recipient,
                event.sujet(),
                Instant.now(),
                "SENT"
        ));
        return recipient;
    }

    public NotificationRecord getLastNotification() {
        return lastNotification.get();
    }
}
