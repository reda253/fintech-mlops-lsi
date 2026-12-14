package ma.fintech.notification.api;

import java.util.Set;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;
import ma.fintech.notification.domain.NotificationType;
import ma.fintech.notification.service.NotificationService;
import ma.fintech.notification.sse.SseHub;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** In-app notifications (contracts/notification-service.yaml), ADMIN and ANALYSTE. */
@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    private static final Set<String> SORTABLE = Set.of("createdAt");

    private final NotificationService notifications;
    private final SseHub hub;

    NotificationController(NotificationService notifications, SseHub hub) {
        this.notifications = notifications;
        this.hub = hub;
    }

    /** Newest first by default. */
    @GetMapping
    PagedModel<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                          @RequestParam(required = false) NotificationType type,
                                          @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC)
                                          Pageable pageable) {
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
        return new PagedModel<>(notifications.list(unreadOnly, type, pageable).map(NotificationResponse::of));
    }

    @PatchMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@PathVariable UUID id) {
        notifications.markRead(id);
    }

    /** Live stream (§3.4). Gateway and Traefik route it with no timeout and no buffering (§6.11). */
    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return hub.subscribe();
    }
}
