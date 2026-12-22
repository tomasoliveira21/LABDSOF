-- A removal keeps its feed position and looks expired to pre-US-45 readers.
ALTER TABLE announcement
    ADD COLUMN edited_at timestamptz,
    ADD COLUMN removed_at timestamptz,
    ADD CONSTRAINT announcement_removed CHECK (
        removed_at IS NULL OR (message = '[removed]' AND expires_at IS NOT NULL)
    );
