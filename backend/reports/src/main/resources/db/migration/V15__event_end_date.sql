-- #346 (spec 346 D5, D6, D13): when the event ends, from EventChanged: its end date, a local date in Europe/Lisbon, and
-- the time it was closed. The retention job counts 30 days from the first of the two. Both are null for a copy written
-- before this migration, until the event's next change: nothing of an event with neither is deleted.
ALTER TABLE event_copy ADD COLUMN end_date date, ADD COLUMN closed_at timestamptz;

-- The same shape for the retention job as for a deleted account (V12): the time the request was anonymised.
COMMENT ON COLUMN help_request.requester_deleted_at IS
    'When the request was anonymised: its requester deleted the account (US-05) or its event ended over 30 days ago (#346)';
