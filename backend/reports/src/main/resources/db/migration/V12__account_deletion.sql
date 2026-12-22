-- US-05 (#88, spec D3, D12): account deletion.
-- The status copy is also the tombstone of a deleted account: a row with status 'Deleted' is never changed back.
CREATE TABLE account_status_copy (
    user_id    text        PRIMARY KEY,
    status     text        NOT NULL CHECK (status IN ('Active', 'Disabled', 'Deleted')),
    version    bigint      NOT NULL CHECK (version >= 1),
    changed_at timestamptz NOT NULL
);

-- A deleted account's help requests keep their statistics only (D12): who asked, what they wrote, where and the
-- retry key go. The checks of V1 (description not blank, map_version >= 1, x and y in [0, 1]) still hold for the values
-- that are present, as a CHECK passes on NULL.
ALTER TABLE help_request
    ALTER COLUMN requester_id DROP NOT NULL,
    ALTER COLUMN client_request_id DROP NOT NULL,
    ALTER COLUMN description DROP NOT NULL,
    ALTER COLUMN map_version DROP NOT NULL,
    ALTER COLUMN x DROP NOT NULL,
    ALTER COLUMN y DROP NOT NULL,
    ADD COLUMN requester_deleted_at timestamptz,
    -- Whole or anonymised, never half: an anonymised request is always Closed
    ADD CONSTRAINT help_request_whole_or_anonymised CHECK (
        (requester_deleted_at IS NULL) = (requester_id IS NOT NULL AND client_request_id IS NOT NULL
            AND description IS NOT NULL AND map_version IS NOT NULL AND x IS NOT NULL AND y IS NOT NULL)
        AND (requester_deleted_at IS NULL OR (requester_id IS NULL AND client_request_id IS NULL
            AND description IS NULL AND map_version IS NULL AND x IS NULL AND y IS NULL AND status = 'Closed')));

-- The same for a deleted account's community reports (D12); an anonymised report may have any status
ALTER TABLE community_report
    ALTER COLUMN reporter_id DROP NOT NULL,
    ALTER COLUMN client_request_id DROP NOT NULL,
    ALTER COLUMN map_version DROP NOT NULL,
    ALTER COLUMN x DROP NOT NULL,
    ALTER COLUMN y DROP NOT NULL,
    ADD COLUMN reporter_deleted_at timestamptz,
    ADD CONSTRAINT community_report_whole_or_anonymised CHECK (
        (reporter_deleted_at IS NULL) = (reporter_id IS NOT NULL AND client_request_id IS NOT NULL
            AND map_version IS NOT NULL AND x IS NOT NULL AND y IS NOT NULL)
        AND (reporter_deleted_at IS NULL OR (reporter_id IS NULL AND client_request_id IS NULL
            AND map_version IS NULL AND x IS NULL AND y IS NULL)));
