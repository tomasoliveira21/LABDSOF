-- No row means private, earning off. The start of the current opt-in period is
-- also the boundary for delayed decisions. Setting it to NULL pauses earning.
CREATE TABLE badge_preferences (
    user_id uuid PRIMARY KEY,
    earning_since timestamptz,
    visibility text NOT NULL CHECK (visibility IN ('Private', 'Hidden'))
);
