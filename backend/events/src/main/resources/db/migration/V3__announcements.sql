CREATE TABLE announcement (
    announcement_id uuid PRIMARY KEY,
    event_id        uuid NOT NULL REFERENCES event(event_id),
    message         text NOT NULL CHECK (char_length(btrim(message)) BETWEEN 1 AND 500),
    published_at    timestamptz NOT NULL,
    expires_at      timestamptz CHECK (expires_at > published_at)
);

CREATE INDEX announcement_feed ON announcement (event_id, published_at DESC, announcement_id);
