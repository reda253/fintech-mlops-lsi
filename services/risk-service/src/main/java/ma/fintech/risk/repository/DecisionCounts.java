package ma.fintech.risk.repository;

/** Automatic decisions over a period, by decision ({@link AssessmentRepository#countDecisions}). */
public record DecisionCounts(long total, long approved, long review, long blocked) {
}
