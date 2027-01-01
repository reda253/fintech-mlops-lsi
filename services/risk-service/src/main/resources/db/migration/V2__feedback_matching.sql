-- Label matching and production labels (§5.9, D67).

-- Set once the decision of a closed review has been compared with the true label and counted.
ALTER TABLE reviews ADD COLUMN truth_compared_at TIMESTAMPTZ;
CREATE INDEX ix_reviews_uncompared ON reviews (closed_at)
    WHERE status = 'TRAITEE' AND truth_compared_at IS NULL;

-- /internal/risk/labels?since= filters on the moment a label became usable, not on its reception.
DROP INDEX ix_feedback_received;
CREATE INDEX ix_feedback_matched ON feedback (matched_at) WHERE matched_at IS NOT NULL;
CREATE INDEX ix_reviews_closed ON reviews (closed_at) WHERE status = 'TRAITEE';
