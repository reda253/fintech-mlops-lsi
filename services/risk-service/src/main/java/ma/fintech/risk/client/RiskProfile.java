package ma.fintech.risk.client;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * customer-service {@code GET /internal/customers/{id}/risk-profile} (D34): exactly the fields of the
 * {@code customer} object of ml-service {@code /predict}. {@code dob} stays an ISO date string, passed
 * through untouched.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RiskProfile(UUID customerId, String dob, String gender, int cityPop, double lat,
                          @JsonProperty("long") double lng, String state) {
}
