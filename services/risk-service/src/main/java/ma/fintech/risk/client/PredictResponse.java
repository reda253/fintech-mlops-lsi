package ma.fintech.risk.client;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** ml-service {@code PredictResponse}. {@code prediction} is informational: the decision uses the set. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PredictResponse(
        @JsonProperty("fraud_probability") Double fraudProbability,
        @JsonProperty("prediction_set") List<Integer> predictionSet,
        @JsonProperty("uncertainty") Double uncertainty,
        @JsonProperty("uncertainty_level") String uncertaintyLevel,
        @JsonProperty("alpha") Double alpha,
        @JsonProperty("model") Model model) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Model(@JsonProperty("name") String name, @JsonProperty("version") String version) {
    }
}
