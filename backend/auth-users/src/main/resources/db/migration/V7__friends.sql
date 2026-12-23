-- Friend links, and the requests and friendships between two accounts (US-61). Spec:
-- Docs/specs/US-61-friend-requests.md, decisions D2, D4 and D12. It only adds tables, so the previous version of the
-- service runs on the new schema.

CREATE TABLE friend_link (
    user_id    uuid        PRIMARY KEY REFERENCES user_account (user_id) ON DELETE CASCADE,
    code       text        NOT NULL UNIQUE CONSTRAINT friend_link_code CHECK (code ~ '^[A-Za-z0-9_-]{22}$'),
    created_at timestamptz NOT NULL
);

-- One row per pair: pending while accepted_at is null (D4)
CREATE TABLE friendship (
    friendship_id uuid        PRIMARY KEY,
    requester_id  uuid        NOT NULL REFERENCES user_account (user_id) ON DELETE CASCADE,
    addressee_id  uuid        NOT NULL REFERENCES user_account (user_id) ON DELETE CASCADE,
    requested_at  timestamptz NOT NULL,
    accepted_at   timestamptz,
    CONSTRAINT friendship_two_people CHECK (requester_id <> addressee_id)
);
CREATE UNIQUE INDEX friendship_pair
    ON friendship (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id));
CREATE INDEX friendship_requester ON friendship (requester_id);
CREATE INDEX friendship_addressee ON friendship (addressee_id);
