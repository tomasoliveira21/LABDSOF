-- #251 (spec US-23 AC-2 D8 to D10): where a help request's location came from. Every request before it was marked
-- on the map, so they are all 'Map'. The phone's accuracy is set only for 'Gps', from 1 to 50 m; the phone's
-- latitude and longitude are never stored (M-1). A deleted account's request (V12, US-05 D12) has no location, so
-- neither a source nor an accuracy (D13).
ALTER TABLE help_request
    ADD COLUMN location_source text DEFAULT 'Map'
        CONSTRAINT help_request_location_source CHECK (location_source IN ('Map', 'Gps')),
    ADD COLUMN location_accuracy_metres integer
        CONSTRAINT help_request_location_accuracy CHECK (
            (location_source = 'Gps' AND location_accuracy_metres IS NOT NULL AND location_accuracy_metres BETWEEN 1 AND 50)
            OR (location_source = 'Map' AND location_accuracy_metres IS NULL)
            OR (location_source IS NULL AND location_accuracy_metres IS NULL));

UPDATE help_request SET location_source = NULL WHERE requester_deleted_at IS NOT NULL;

ALTER TABLE help_request
    ADD CONSTRAINT help_request_location_source_whole_or_anonymised CHECK (
        (location_source IS NULL) = (requester_deleted_at IS NOT NULL));
