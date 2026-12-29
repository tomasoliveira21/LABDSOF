-- US-52 (#110, spec D11, D12): a field task may target a community report, sent to a team to be checked on site
-- (Verify) or, with US-53, to be fixed (Fix). A help request is still the only target of an Assist task.
ALTER TABLE field_task
    ALTER COLUMN help_request_id DROP NOT NULL,
    ADD COLUMN report_id uuid REFERENCES community_report (id) ON DELETE CASCADE,
    -- The team's answer to a Verify task: whether the problem was there
    ADD COLUMN found boolean,
    -- The sub of the reviewer who sent the report; a route is in the request's history (V3)
    ADD COLUMN dispatched_by text,
    ADD CONSTRAINT field_task_one_target CHECK (num_nonnulls(help_request_id, report_id) = 1),
    ADD CONSTRAINT field_task_assists_a_request CHECK ((purpose = 'Assist') = (help_request_id IS NOT NULL)),
    ADD CONSTRAINT field_task_answered_with_value CHECK ((status = 'Answered') = (found IS NOT NULL)),
    ADD CONSTRAINT field_task_only_verify_answered CHECK (found IS NULL OR purpose = 'Verify');

-- One live task per report, as per request (V7)
CREATE UNIQUE INDEX field_task_one_live_per_report ON field_task (report_id) WHERE status IN ('Open', 'Accepted');

-- The last check of each report the reviewers list (spec D8)
CREATE INDEX field_task_report ON field_task (report_id, dispatched_at) WHERE report_id IS NOT NULL;
