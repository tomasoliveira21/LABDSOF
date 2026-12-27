-- US-08 D2, D3: one row per change of a membership's role that happened, with the name of the member who decided
-- it, copied at the time (never updated afterwards) and the time it was decided. The membership row keeps only its
-- last change, which is not what "the change is recorded with my name and the time" asks for.
-- actor_name is null for an actor whose account has no display name yet, and is cleared when the account is
-- deleted (US-05, assessment §7.4); the opaque actor_user_id stays either way.
CREATE TABLE event_membership_change (
    change_id     bigserial   PRIMARY KEY,
    event_id      uuid        NOT NULL,
    user_id       uuid        NOT NULL,
    role          text        NOT NULL CONSTRAINT event_membership_change_role
                              CHECK (role IN ('EventAdmin', 'RegularUser')),
    actor_user_id uuid        NOT NULL,
    actor_name    text        CONSTRAINT event_membership_change_actor_name
                              CHECK (char_length(actor_name) BETWEEN 1 AND 100 AND btrim(actor_name) <> ''),
    occurred_at   timestamptz NOT NULL
);
CREATE INDEX event_membership_change_membership ON event_membership_change (event_id, user_id, occurred_at DESC);
