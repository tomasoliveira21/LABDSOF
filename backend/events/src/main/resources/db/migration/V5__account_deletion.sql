-- US-05 (#88, spec Docs/specs/US-05-delete-my-account.md D3, D18): account deletion.
--
-- Events already received UserStatusChanged and UserDeleted on events.auth-users-events (the bindings exist since
-- #212) and acknowledged them as types it did not handle. It handles them now: this table keeps each account's
-- status, so a Disabled or Deleted account is refused on every request, and a 'Deleted' row is the tombstone of a
-- deleted account (only the sub and the time), never changed back, so a late message about the user is dropped.
-- Applied like the other copies: full state with a version (API outline 7.3).
CREATE TABLE account_status_copy (
    user_id    uuid        PRIMARY KEY,
    status     text        NOT NULL
                           CONSTRAINT account_status_copy_status CHECK (status IN ('Active', 'Disabled', 'Deleted')),
    version    bigint      NOT NULL CONSTRAINT account_status_copy_version CHECK (version >= 1),
    changed_at timestamptz NOT NULL
);
