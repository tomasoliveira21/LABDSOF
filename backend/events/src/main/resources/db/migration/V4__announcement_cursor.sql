-- Existing V3 notices retain their display order. Each event then advances independently.
ALTER TABLE announcement ADD COLUMN feed_position bigint;
WITH ranked AS (
    SELECT announcement_id,
           row_number() OVER (PARTITION BY event_id ORDER BY published_at, announcement_id DESC) AS position
    FROM announcement
)
UPDATE announcement AS a SET feed_position = ranked.position
FROM ranked WHERE ranked.announcement_id = a.announcement_id;

ALTER TABLE announcement ALTER COLUMN feed_position SET NOT NULL;
ALTER TABLE announcement ADD CONSTRAINT positive_feed_position CHECK (feed_position > 0);
DROP INDEX announcement_feed;
CREATE UNIQUE INDEX announcement_feed ON announcement (event_id, feed_position);
