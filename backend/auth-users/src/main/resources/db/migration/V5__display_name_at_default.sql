-- An insert that leaves display_name_at out gets the insert's time. Spec: Docs/specs/US-04-edit-name-and-password.md,
-- decision D5. An Auth & Users from before US-04 does not know the column, and Flyway lets it start on this schema, so
-- without a default its first GET /me of a new account would fail. V4 is not edited: it is already applied.

ALTER TABLE user_account ALTER COLUMN display_name_at SET DEFAULT now();
