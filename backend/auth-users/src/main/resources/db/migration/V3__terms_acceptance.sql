-- The terms version a user accepted when signing up, and when. Spec: Docs/specs/US-03-sign-up.md, decision D9.
-- Both are NULL for an account that signed up before the terms existed, or whose token carried no terms (D7).

ALTER TABLE user_account
    ADD COLUMN terms_version text,
    ADD COLUMN terms_accepted_at timestamptz;

-- A terms record is whole or absent: a version without a time, or a time without a version, is refused.
ALTER TABLE user_account
    ADD CONSTRAINT user_account_terms_both CHECK ((terms_version IS NULL) = (terms_accepted_at IS NULL));

ALTER TABLE user_account
    ADD CONSTRAINT user_account_terms_version_length CHECK (char_length(terms_version) BETWEEN 1 AND 32);
