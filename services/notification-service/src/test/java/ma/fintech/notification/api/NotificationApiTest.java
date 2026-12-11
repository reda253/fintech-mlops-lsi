package ma.fintech.notification.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;
import ma.fintech.notification.repository.NotificationRepository;
import ma.fintech.notification.sse.SseHub;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * REST + SSE against a real PostgreSQL, JWT decoding mocked (contracts/notification-service.yaml).
 * RabbitMQ listeners are off here; AlertListenerTest covers the messaging. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false"})
@AutoConfigureMockMvc
@Import(NotificationApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class NotificationApiTest {

    private static final String NOTIFICATIONS = "/api/v1/notifications";
    private static final String STREAM = NOTIFICATIONS + "/stream";
    private static final Instant T0 = Instant.parse("2026-11-20T14:03:12Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:16-alpine");
        }
    }

    @Autowired MockMvc mvc;
    @Autowired NotificationRepository notifications;
    @Autowired SseHub hub;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        notifications.deleteAll();
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ADMIN", "ANALYSTE", "SIMULATEUR" -> jwt(call.getArgument(0));
            default -> throw new BadJwtException("bad signature");
        });
    }

    @AfterEach
    void closeStreams() {
        hub.completeAll();
    }

    // ---- security

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get(NOTIFICATIONS)).andExpect(status().isUnauthorized());
        mvc.perform(get(STREAM)).andExpect(status().isUnauthorized());
    }

    @Test
    void simulatorIs403() throws Exception {
        mvc.perform(get(NOTIFICATIONS).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
        mvc.perform(get(STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
        mvc.perform(patch(NOTIFICATIONS + "/{id}/read", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
    }

    // ---- list

    @Test
    void listsNewestFirstWithThePageMeta() throws Exception {
        Notification older = save(NotificationType.REVUE, T0);
        Notification newer = save(NotificationType.BLOCAGE, T0.plusSeconds(60));

        mvc.perform(get(NOTIFICATIONS).header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(newer.getId().toString()))
                .andExpect(jsonPath("$.content[0].type").value("BLOCAGE"))
                .andExpect(jsonPath("$.content[0].transactionId").value(newer.getTransactionId().toString()))
                .andExpect(jsonPath("$.content[0].amount").value(842.17))
                .andExpect(jsonPath("$.content[0].reason").value("MODELE_CONFIANT"))
                .andExpect(jsonPath("$.content[0].message").value("Transaction 842.17 USD bloquée"))
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-11-20T14:04:12Z"))
                .andExpect(jsonPath("$.content[1].id").value(older.getId().toString()))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(1));
    }

    @Test
    void filtersByTypeAndUnread() throws Exception {
        save(NotificationType.REVUE, T0);
        Notification read = save(NotificationType.BLOCAGE, T0.plusSeconds(1));
        Notification unread = save(NotificationType.BLOCAGE, T0.plusSeconds(2));
        markRead(read.getId()).andExpect(status().isNoContent());

        mvc.perform(get(NOTIFICATIONS).param("type", "BLOCAGE").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(NOTIFICATIONS).param("type", "BLOCAGE").param("unreadOnly", "true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(unread.getId().toString()));
        mvc.perform(get(NOTIFICATIONS).param("unreadOnly", "true").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    @Test
    void pagesAndRejectsUnknownSortOrType() throws Exception {
        for (int i = 0; i < 3; i++) {
            save(NotificationType.REVUE, T0.plusSeconds(i));
        }
        mvc.perform(get(NOTIFICATIONS).param("page", "1").param("size", "2").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get(NOTIFICATIONS).param("sort", "message,asc").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(NOTIFICATIONS).param("type", "APPROBATION").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isBadRequest());
    }

    // ---- read

    @Test
    void markReadIsIdempotent() throws Exception {
        Notification n = save(NotificationType.REVUE, T0);

        markRead(n.getId()).andExpect(status().isNoContent());
        Instant firstReadAt = notifications.findById(n.getId()).orElseThrow().getReadAt();
        markRead(n.getId()).andExpect(status().isNoContent());

        Notification stored = notifications.findById(n.getId()).orElseThrow();
        assertThat(stored.isRead()).isTrue();
        assertThat(stored.getReadAt()).isEqualTo(firstReadAt);
    }

    @Test
    void markReadOfUnknownIdIs404ProblemDetail() throws Exception {
        markRead(UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    // ---- stream

    @Test
    void streamPushesEachNotificationAsAnSseEvent() throws Exception {
        MvcResult stream = mvc.perform(get(STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(request().asyncStarted())
                .andReturn();
        assertThat(stream.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(stream.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-cache");

        NotificationResponse pushed = NotificationResponse.of(save(NotificationType.BLOCAGE, T0));
        hub.broadcast(pushed);
        hub.heartbeat();

        String body = stream.getResponse().getContentAsString();
        assertThat(body)
                .startsWith(":connected\n\n")
                .contains("event:notification\nid:" + pushed.id() + "\ndata:{")
                .contains("\"type\":\"BLOCAGE\"")
                .contains("\"transactionId\":\"" + pushed.transactionId() + "\"")
                .endsWith(":ping\n\n");

        // The async dispatch that ends the stream goes through the security chain again.
        hub.completeAll();
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk());
    }

    private ResultActions markRead(UUID id) throws Exception {
        return mvc.perform(patch(NOTIFICATIONS + "/{id}/read", id).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"));
    }

    private Notification save(NotificationType type, Instant createdAt) {
        String message = type == NotificationType.BLOCAGE ? "Transaction 842.17 USD bloquée" : "Transaction 842.17 USD en revue";
        return notifications.save(new Notification(UUID.randomUUID(), type, UUID.randomUUID(),
                new BigDecimal("842.17"), "MODELE_CONFIANT", message, createdAt));
    }

    private static Jwt jwt(String role) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user-" + role)
                .claim("preferred_username", role.toLowerCase()).claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
