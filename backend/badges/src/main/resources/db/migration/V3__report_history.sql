CREATE TABLE processed_message (
    message_id uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);

-- Keep a withdrawal even when it arrives first, so a delayed confirmation cannot restore credit.
CREATE TABLE report_credit (
    report_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    version bigint NOT NULL CHECK (version > 0),
    confirmed boolean NOT NULL
);
CREATE INDEX report_credit_account ON report_credit (user_id, confirmed);
