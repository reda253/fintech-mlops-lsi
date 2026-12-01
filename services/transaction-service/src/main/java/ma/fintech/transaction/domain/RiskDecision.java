package ma.fintech.transaction.domain;

/** risk-service decision (contracts/common.yaml {@code RiskDecision}) and the status it leads to. */
public enum RiskDecision {
    APPROUVER(TransactionStatus.APPROUVEE),
    REVUE(TransactionStatus.EN_REVUE),
    BLOQUER(TransactionStatus.BLOQUEE);

    private final TransactionStatus status;

    RiskDecision(TransactionStatus status) {
        this.status = status;
    }

    public TransactionStatus status() {
        return status;
    }
}
