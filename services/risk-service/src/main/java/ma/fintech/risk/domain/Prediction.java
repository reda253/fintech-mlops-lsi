package ma.fintech.risk.domain;

import java.util.List;

/**
 * A usable answer of ml-service {@code /predict}. {@code modelVersion} is opaque ("1", "mock", ...):
 * the registry version can change without risk-service knowing (D48 handoff).
 *
 * @param latencyMs wall time of the call seen from risk-service, retries included
 */
public record Prediction(double fraudProbability, List<Integer> predictionSet, double uncertainty,
                         UncertaintyLevel uncertaintyLevel, Double alpha, String modelName, String modelVersion,
                         double latencyMs) {

    public Prediction {
        predictionSet = List.copyOf(predictionSet);
    }
}
