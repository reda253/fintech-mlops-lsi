-- Aggregate-only evidence for one synthetic run; never export cards or payloads.
\set ON_ERROR_STOP on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '15s';
SET LOCAL lock_timeout = '2s';
WITH selected AS (
  SELECT id, status, decision_source, model_version
  FROM "transaction".transactions
  WHERE trans_num LIKE :'run_prefix' || '-%'
), emitted AS (
  SELECT o.id, o.published_at
  FROM "transaction".outbox_events o JOIN selected t ON o.aggregate_id = t.id::text
  WHERE o.event_type LIKE 'transaction.decided.%'
)
SELECT json_build_object(
  'transactions', (SELECT count(*) FROM selected),
  'final_decisions', (SELECT count(*) FROM selected WHERE status <> 'EN_ATTENTE'),
  'pending_transactions', (SELECT count(*) FROM selected WHERE status = 'EN_ATTENTE'),
  'automatic_approvals_without_model', (SELECT count(*) FROM selected
      WHERE status = 'APPROUVEE' AND decision_source = 'AUTO' AND model_version IS NULL),
  'decision_events', (SELECT count(*) FROM emitted),
  'outbox_pending', (SELECT count(*) FROM emitted WHERE published_at IS NULL),
  'events_missing_from_audit', (SELECT count(*) FROM emitted e LEFT JOIN audit.audit_events a
      ON a.event_id = e.id WHERE a.event_id IS NULL)
);
COMMIT;
