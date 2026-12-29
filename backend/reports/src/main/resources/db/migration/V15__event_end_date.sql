-- #346 (spec 346 D5, D6): the event's end date, a local date in Europe/Lisbon, from EventChanged. The retention job
-- counts 30 days from it. Null for a copy written before this migration, until the event's next change: nothing of an
-- event with no known end date is deleted.
ALTER TABLE event_copy ADD COLUMN end_date date;

-- The same shape for the retention job as for a deleted account (V12): the time the request was anonymised.
COMMENT ON COLUMN help_request.requester_deleted_at IS
    'When the request was anonymised: its requester deleted the account (US-05) or its event ended over 30 days ago (#346)';
