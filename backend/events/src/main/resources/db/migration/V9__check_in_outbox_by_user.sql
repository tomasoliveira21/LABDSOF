-- UserDeleted removes pending and published attendance messages for one account across all events.
CREATE INDEX outbox_check_in_user ON outbox ((body->'payload'->>'userId'))
    WHERE type = 'CheckInRecorded';
