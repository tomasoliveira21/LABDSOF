-- Separate from the invitation. Existing events also receive their own venue code.
ALTER TABLE event ADD COLUMN venue_code uuid NOT NULL UNIQUE DEFAULT gen_random_uuid();

CREATE TABLE attendance_check_in (
    event_id uuid NOT NULL REFERENCES event(event_id),
    user_id uuid NOT NULL,
    checked_in_at timestamptz NOT NULL,
    PRIMARY KEY (event_id, user_id),
    -- Membership removal keeps the versioned copy. UserDeleted deletes it (US-05 D18).
    FOREIGN KEY (event_id, user_id) REFERENCES membership_copy(event_id, user_id) ON DELETE CASCADE
);
