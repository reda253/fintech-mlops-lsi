package ma.fintech.audit.domain;

/** What an audit event is about; matches the CHECK constraint on {@code audit_events.entity_type}. */
public enum EntityType {
    TRANSACTION,
    REVIEW,
    USER
}
