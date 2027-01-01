package ma.fintech.risk.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A production label for the ML pipeline (§5.9): what was decided, and what it turned out to be.
 *
 * @param truth      1 = fraud, 0 = legitimate
 * @param labelledAt when the label became usable: matched (CHARGEBACK) or review closed (ANALYSTE)
 */
public record Label(String transNum, UUID transactionId, RiskDecision decision, List<Integer> predictionSet,
                    Double fraudProbability, String modelVersion, int truth, Source source, Instant labelledAt) {

    public enum Source {
        /** Simulated chargeback: the true Sparkov label. */
        CHARGEBACK,
        /** Final decision of an analyst: an opinion, not the truth. */
        ANALYSTE
    }
}
