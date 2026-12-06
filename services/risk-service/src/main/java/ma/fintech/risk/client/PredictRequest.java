package ma.fintech.risk.client;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;
import ma.fintech.risk.domain.Assessment.Subject;

/**
 * Body of ml-service {@code POST /predict} (contracts/ml-service.yaml): raw Sparkov fields in
 * snake_case. Features are computed inside the model pipeline (D13), never here.
 */
public record PredictRequest(
        @JsonProperty("transaction_id") UUID transactionId,
        @JsonProperty("trans_datetime") String transDatetime,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("category") String category,
        @JsonProperty("merch_lat") double merchLat,
        @JsonProperty("merch_long") double merchLong,
        @JsonProperty("customer") Customer customer) {

    /** Local time without offset, as in Sparkov ({@code 2020-07-14T02:13:45}). */
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public record Customer(
            @JsonProperty("dob") String dob,
            @JsonProperty("gender") String gender,
            @JsonProperty("city_pop") int cityPop,
            @JsonProperty("lat") double lat,
            @JsonProperty("long") double lng,
            @JsonProperty("state") String state) {
    }

    public static PredictRequest of(Subject subject, RiskProfile profile) {
        return new PredictRequest(subject.transactionId(), format(subject.transDateTime()), subject.amount(),
                subject.category(), subject.merchLat(), subject.merchLong(),
                new Customer(profile.dob(), profile.gender(), profile.cityPop(), profile.lat(), profile.lng(),
                        profile.state()));
    }

    private static String format(LocalDateTime dateTime) {
        return LOCAL.format(dateTime);
    }
}
