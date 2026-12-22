-- US-05 (#88, spec Docs/specs/US-05-delete-my-account.md D3, D20): account deletion. V5, as the open #309 (badge
-- preferences) takes V4.
--
-- Badges reads UserStatusChanged and UserDeleted from badges.auth-users-events. This table keeps each account's
-- status, so a Disabled or Deleted account is refused on every request, and a 'Deleted' row is the tombstone of a
-- deleted account (only the sub and the time), never changed back, so a ReportConfirmed that waited in
-- badges.reports-events from before the deletion earns nothing.
CREATE TABLE account_status_copy (
    user_id    uuid        PRIMARY KEY,
    status     text        NOT NULL
                           CONSTRAINT account_status_copy_status CHECK (status IN ('Active', 'Disabled', 'Deleted')),
    version    bigint      NOT NULL CONSTRAINT account_status_copy_version CHECK (version >= 1),
    changed_at timestamptz NOT NULL
);
