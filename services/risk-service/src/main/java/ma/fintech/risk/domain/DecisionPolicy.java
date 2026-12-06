package ma.fintech.risk.domain;

import java.util.Collection;
import java.util.Set;

/**
 * Three-way decision on the conformal prediction set returned by ml-service (§2.5, D12). ml-service
 * never decides: it only says which classes are plausible at level alpha.
 * <ul>
 *   <li>{@code [0]} (only "legitimate" is plausible): APPROUVER</li>
 *   <li>{@code [1]} (only "fraud" is plausible): BLOQUER</li>
 *   <li>{@code [0,1]} or {@code []}: REVUE, a human decides</li>
 * </ul>
 * Anything else, or no answer at all, is REVUE too: nothing is ever approved without the model.
 */
public final class DecisionPolicy {

    public static final PolicyOutcome ML_UNAVAILABLE =
            new PolicyOutcome(RiskDecision.REVUE, DecisionReason.ML_INDISPONIBLE);
    public static final PolicyOutcome CUSTOMER_UNAVAILABLE =
            new PolicyOutcome(RiskDecision.REVUE, DecisionReason.CLIENT_INDISPONIBLE);

    private static final Set<Integer> LEGITIMATE = Set.of(0);
    private static final Set<Integer> FRAUD = Set.of(1);
    private static final Set<Integer> CLASSES = Set.of(0, 1);

    private DecisionPolicy() {
    }

    /** @param predictionSet the conformal set, {@code null} when the model gave no usable answer */
    public static PolicyOutcome decide(Collection<Integer> predictionSet) {
        if (!isValid(predictionSet)) {
            return ML_UNAVAILABLE;
        }
        Set<Integer> set = Set.copyOf(predictionSet);
        if (set.equals(LEGITIMATE)) {
            return new PolicyOutcome(RiskDecision.APPROUVER, DecisionReason.MODELE_CONFIANT);
        }
        if (set.equals(FRAUD)) {
            return new PolicyOutcome(RiskDecision.BLOQUER, DecisionReason.MODELE_CONFIANT);
        }
        return new PolicyOutcome(RiskDecision.REVUE, DecisionReason.MODELE_INCERTAIN);
    }

    /** A set of at most two distinct elements, each 0 or 1. */
    public static boolean isValid(Collection<Integer> predictionSet) {
        return predictionSet != null
                && predictionSet.size() <= 2
                && predictionSet.stream().allMatch(c -> c != null && CLASSES.contains(c))
                && Set.copyOf(predictionSet).size() == predictionSet.size();
    }
}
