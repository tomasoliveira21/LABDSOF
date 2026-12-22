-- US-54 already recorded eligible credits. Fill missing event badges without replaying messages.
INSERT INTO badge_progress (user_id, track, event_id, qualifying_count, tier)
SELECT user_id, 'EventReporter', event_id, count(*),
       CASE WHEN count(*) >= 500 THEN 'Diamond'
            WHEN count(*) >= 100 THEN 'Platinum'
            WHEN count(*) >= 50  THEN 'Gold'
            WHEN count(*) >= 10  THEN 'Silver'
            WHEN count(*) >= 3   THEN 'Bronze'
            ELSE 'Wood' END
FROM report_credit
WHERE confirmed
GROUP BY user_id, event_id
ON CONFLICT ON CONSTRAINT badge_progress_key DO NOTHING;
