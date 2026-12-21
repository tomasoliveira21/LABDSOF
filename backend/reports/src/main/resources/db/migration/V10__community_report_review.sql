-- US-50 (#108, spec D8, D9): confirm or reject a report.
-- The version is sent in ReportConfirmed, so a consumer ignores an older state (API outline §7.3): 1 when the report is
-- made, one more at each change. The reports already saved have not changed yet.
ALTER TABLE community_report ADD COLUMN version bigint NOT NULL DEFAULT 1 CHECK (version >= 1);

-- Every decision on a report: who, when, the old and the new status (assessment AC-10, T19). Rows are only added.
-- The member's name is not copied: nothing shows this history yet (assessment M-7).
CREATE TABLE community_report_change (
    id            bigserial   PRIMARY KEY,
    report_id     uuid        NOT NULL REFERENCES community_report (id) ON DELETE CASCADE,
    event_id      uuid        NOT NULL,
    actor_user_id text        NOT NULL,
    changed_at    timestamptz NOT NULL,
    old_status    text        NOT NULL,
    new_status    text        NOT NULL
);

CREATE INDEX community_report_change_report ON community_report_change (event_id, report_id, id);
