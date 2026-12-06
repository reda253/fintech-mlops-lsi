package ma.fintech.risk.api;

import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import ma.fintech.risk.api.ReviewDtos.ReviewDecisionRequest;
import ma.fintech.risk.api.ReviewDtos.ReviewResponse;
import ma.fintech.risk.domain.ReviewStatus;
import ma.fintech.risk.service.ReviewService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Human review queue for analysts (§3.7, ANALYSTE only). */
@RestController
@RequestMapping("/api/v1/risk/reviews")
class ReviewController {

    /** JWT claim holding the username (auth-service). */
    static final String USERNAME_CLAIM = "preferred_username";
    private static final Set<String> SORTABLE = Set.of("openedAt", "closedAt");

    private final ReviewService reviews;

    ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    /** Oldest first by default, so the queue is worked in arrival order. */
    @GetMapping
    PagedModel<ReviewResponse> list(@RequestParam(required = false) ReviewStatus status,
                                    @PageableDefault(sort = "openedAt", direction = Sort.Direction.ASC)
                                    Pageable pageable) {
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
        return new PagedModel<>(reviews.list(status, pageable).map(ReviewResponse::of));
    }

    @GetMapping("/{id}")
    ReviewResponse get(@PathVariable UUID id) {
        return ReviewResponse.of(reviews.get(id));
    }

    @PostMapping("/{id}/decision")
    ReviewResponse decide(@PathVariable UUID id, @Valid @RequestBody ReviewDecisionRequest request,
                          @AuthenticationPrincipal Jwt jwt) {
        return ReviewResponse.of(reviews.decide(id, request.decision().finalDecision, request.comment(),
                request.version(), analyst(jwt)));
    }

    static String analyst(Jwt jwt) {
        String username = jwt.getClaimAsString(USERNAME_CLAIM);
        return username == null || username.isBlank() ? jwt.getSubject() : username;
    }
}
