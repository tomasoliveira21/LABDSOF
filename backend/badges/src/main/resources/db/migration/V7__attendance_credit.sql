-- An equality key for each credited event, without the venue code, event UUID or check-in time.
-- Pausing keeps the preference row. UserDeleted removes it and the account's keys together.
CREATE TABLE attendance_credit (
    user_id uuid NOT NULL REFERENCES badge_preferences(user_id) ON DELETE CASCADE,
    event_key bytea NOT NULL,
    PRIMARY KEY (user_id, event_key)
);
