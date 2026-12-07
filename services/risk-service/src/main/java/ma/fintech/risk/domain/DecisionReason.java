package ma.fintech.risk.domain;

/** contracts/common.yaml {@code DecisionReason}. */
public enum DecisionReason {
    /** Singleton prediction set. */
    MODELE_CONFIANT,
    /** Set {0,1} or empty. */
    MODELE_INCERTAIN,
    /** ml-service down, slow, failing, circuit open or unreadable answer (fail-safe). */
    ML_INDISPONIBLE,
    /** Customer profile unavailable and not cached (D59). */
    CLIENT_INDISPONIBLE
}
