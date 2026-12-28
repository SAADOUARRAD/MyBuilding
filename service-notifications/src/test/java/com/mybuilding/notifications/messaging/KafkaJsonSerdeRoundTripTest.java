package com.mybuilding.notifications.messaging;

import com.mybuilding.notifications.messaging.event.NotificationEmailRequestedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class KafkaJsonSerdeRoundTripTest {

    @Test
    void shouldSerializeAndDeserializeNotificationEmailRequestedEvent() {
        UUID eventId = UUID.randomUUID();
        String now = "2026-12-28T21:50:00Z";
        NotificationEmailRequestedEvent event = new NotificationEmailRequestedEvent(
                eventId,
                1,
                now,
                "KEY-10",
                10L,
                "ahmed.alami@mybuilding.ma",
                "Nouvel incident #10",
                "Fuite d'eau"
        );

        try (JsonSerializer<NotificationEmailRequestedEvent> serializer = new JsonSerializer<>();
             JsonDeserializer<NotificationEmailRequestedEvent> deserializer = new JsonDeserializer<>()) {

            deserializer.configure(Map.of(
                    JsonDeserializer.USE_TYPE_INFO_HEADERS, false,
                    JsonDeserializer.VALUE_DEFAULT_TYPE, NotificationEmailRequestedEvent.class.getName(),
                    JsonDeserializer.TRUSTED_PACKAGES, "*"
            ), false);

            byte[] payload = serializer.serialize("notification.email.requested", event);
            NotificationEmailRequestedEvent decoded = deserializer.deserialize("notification.email.requested", payload);

            assertNotNull(decoded);
            assertEquals(eventId, decoded.eventId());
            assertEquals(1, decoded.eventVersion());
            assertEquals(now, decoded.occurredAt());
            assertEquals("KEY-10", decoded.correlationId());
            assertEquals(10L, decoded.ticketId());
            assertEquals("ahmed.alami@mybuilding.ma", decoded.email());
            assertEquals("Nouvel incident #10", decoded.sujet());
            assertEquals("Fuite d'eau", decoded.contenu());
        }
    }
}
