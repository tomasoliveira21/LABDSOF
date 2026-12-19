-- US-51 (#109, spec D8): the member's name in the record of every decision on a report, copied from the token's name
-- claim when it is saved, as help_request_change has it (V5, spec US-28 D5). Null when the token has none; at most 200
-- characters (Actor). Personal data: API outline §7.4 plans to remove it on UserDeleted (US-05), keeping actor_user_id.
-- The decisions recorded before this have no name.
-- This replaces the statement of V10 that the member's name is not copied: assessment M-7 was amended on
-- 19 December 2026 for this record, which no page shows yet.
ALTER TABLE community_report_change ADD COLUMN actor_name text;
