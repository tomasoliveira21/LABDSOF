ALTER TABLE triage_suggestion ADD COLUMN suggestion_stored_at timestamptz;

-- Older suggestions still awaiting a decision keep their original worker timestamp.
-- A prior manual decision already replaced updated_at, so its original timestamp is unknown.
UPDATE triage_suggestion
SET suggestion_stored_at = updated_at
WHERE state = 'Suggested' AND suggested_category IS NOT NULL AND suggested_priority IS NOT NULL;

CREATE INDEX help_request_submitted_at ON help_request (submitted_at);
