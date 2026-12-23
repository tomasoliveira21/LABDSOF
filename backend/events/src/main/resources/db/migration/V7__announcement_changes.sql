-- Until the first edit, feed_position is also the original publication position.
-- This also works for rows inserted by the previous service during a rollout.
ALTER TABLE announcement
    ADD COLUMN publication_position bigint,
    ADD COLUMN version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    ADD COLUMN edited_at timestamptz,
    ADD COLUMN removed_at timestamptz,
    ADD CONSTRAINT announcement_removed CHECK (
        removed_at IS NULL OR (message = '[removed]' AND expires_at IS NOT NULL)
    );
