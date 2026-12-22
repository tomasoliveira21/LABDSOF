-- US-38 D1: a shuttle can be marked delayed or cancelled, and the change is stored with its time and its author.
-- Scheduled is the default, so every option stored before this migration reads as scheduled without being touched.
ALTER TABLE transport_option
    ADD COLUMN status text NOT NULL DEFAULT 'Scheduled'
        CONSTRAINT transport_option_status CHECK (status IN ('Scheduled', 'Delayed', 'Cancelled')),
    ADD COLUMN delay_minutes integer
        CONSTRAINT transport_option_delay_minutes CHECK (delay_minutes BETWEEN 1 AND 1440),
    ADD COLUMN status_note text
        CONSTRAINT transport_option_status_note
        CHECK (char_length(status_note) BETWEEN 1 AND 200 AND status_note ~ '\S'),
    ADD COLUMN status_changed_at timestamptz,
    ADD COLUMN status_changed_by uuid,
    -- Only a delayed shuttle carries minutes, and only a shuttle carries a status at all (D1, D2)
    ADD CONSTRAINT transport_option_status_fields
        CHECK ((status = 'Delayed') = (delay_minutes IS NOT NULL)
               AND (status = 'Scheduled' OR mode = 'Shuttle')),
    -- A status other than the default was decided by someone, at a time (AC-1)
    ADD CONSTRAINT transport_option_status_decided
        CHECK (status = 'Scheduled' OR (status_changed_at IS NOT NULL AND status_changed_by IS NOT NULL));
