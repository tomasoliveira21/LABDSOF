-- When the account's name was taken: the iat of the token that carried it, so a later token with another name is
-- followed and an older one is not. Spec: Docs/specs/US-04-edit-name-and-password.md, decision D5.
-- An existing account holds the name it was created with, so its name is as old as the account.

ALTER TABLE user_account ADD COLUMN display_name_at timestamptz;
UPDATE user_account SET display_name_at = created_at;
ALTER TABLE user_account ALTER COLUMN display_name_at SET NOT NULL;
