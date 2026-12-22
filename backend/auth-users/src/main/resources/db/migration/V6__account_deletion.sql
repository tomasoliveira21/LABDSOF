-- The deletion of an account that has begun and not finished (US-05). Spec: Docs/specs/US-05-delete-my-account.md,
-- decision D24. All four are NULL unless status is 'DeletionPending': the row itself goes when the deletion finishes.

ALTER TABLE user_account
    ADD COLUMN deletion_requested_at    timestamptz,
    ADD COLUMN deletion_attempts        integer,
    ADD COLUMN deletion_next_attempt_at timestamptz,
    -- The correlation id of the request that asked for it, for the log lines and the UserDeleted of a later retry
    ADD COLUMN deletion_correlation_id  text;

-- What the retry job reads every 10 s (D27)
CREATE INDEX user_account_deletion_due ON user_account (deletion_next_attempt_at) WHERE status = 'DeletionPending';
