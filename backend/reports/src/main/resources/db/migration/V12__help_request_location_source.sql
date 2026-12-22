-- #251 (spec US-23 AC-2 D8 to D10): where a help request's location came from. Every request before it was marked
-- on the map, so they are all 'Map'. The phone's accuracy is set only for 'Gps', from 1 to 50 m; the phone's
-- latitude and longitude are never stored (M-1).
ALTER TABLE help_request
    ADD COLUMN location_source text NOT NULL DEFAULT 'Map'
        CONSTRAINT help_request_location_source CHECK (location_source IN ('Map', 'Gps')),
    ADD COLUMN location_accuracy_metres integer
        CONSTRAINT help_request_location_accuracy CHECK (
            (location_source = 'Gps' AND location_accuracy_metres IS NOT NULL AND location_accuracy_metres BETWEEN 1 AND 50)
            OR (location_source = 'Map' AND location_accuracy_metres IS NULL));
