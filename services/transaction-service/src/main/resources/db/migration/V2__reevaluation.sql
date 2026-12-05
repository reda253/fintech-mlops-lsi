-- transaction-service V2: what the EN_ATTENTE re-evaluation job needs (§3.6, D56).
-- correlation_id: the job decides outside the original request, its event must keep that request's id.
-- last_attempt_at: the job skips rows it just tried, so a 30 s tick does not hammer a recovering risk-service.
ALTER TABLE transactions ADD COLUMN correlation_id  UUID;
ALTER TABLE transactions ADD COLUMN last_attempt_at TIMESTAMPTZ;

-- The job only reads EN_ATTENTE rows, oldest first; keep that scan small even with millions of decided rows.
CREATE INDEX ix_transactions_pending ON transactions (created_at) WHERE status = 'EN_ATTENTE';
