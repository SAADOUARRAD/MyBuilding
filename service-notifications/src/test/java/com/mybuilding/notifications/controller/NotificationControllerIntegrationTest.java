package com.mybuilding.notifications.controller;

import com.mybuilding.notifications.messaging.NotificationConsumer;
import com.mybuilding.notifications.messaging.event.NotificationEmailRequestedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "management.health.mail.enabled=false"
})
@AutoConfigureMockMvc
@TestPropertySource(locations = "file:../config-repo/service-notifications.properties")
class NotificationControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationConsumer consumer;

    @MockBean
    private JavaMailSender mailSender;

    @Test
    void shouldConsumeIncidentEventSendEmailAndExposeLastNotification() throws Exception {
        // Avant tout événement -> 404 format ControllerAdvice uniforme
        mockMvc.perform(get("/api/notifications/last"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Simulation réception Kafka
        consumer.recevoir(new NotificationEmailRequestedEvent(
                UUID.randomUUID(),
                1,
                Instant.now().toString(),
                "INT-KEY-42",
                42L,
                "ahmed@mybuilding.ma",
                "Nouvel incident #42",
                "Un nouvel incident a été créé."
        ), 0, 0L);

        org.mockito.ArgumentCaptor<SimpleMailMessage> captor = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("noreply@mybuilding.local", captor.getValue().getFrom());

        mockMvc.perform(get("/api/notifications/last"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(42))
                .andExpect(jsonPath("$.recipient").value("ahmed@mybuilding.ma"))
                .andExpect(jsonPath("$.status").value("SENT"));
    }
}
