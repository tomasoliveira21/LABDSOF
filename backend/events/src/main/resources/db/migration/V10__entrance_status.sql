-- US-59 (#118): the status of an entrance, set by a member with Entrances.Update, with when and by whom. All three
-- or none, and only on an entrance. It is not part of the point's version: setting it does not make a rename or a
-- move of the same point fail, and PointOfInterestChanged does not carry it (spec US-59 D2, D3).
ALTER TABLE point_of_interest
    ADD COLUMN entrance_state text
        CONSTRAINT point_of_interest_entrance_state
            CHECK (entrance_state IN ('ShortQueue', 'MediumQueue', 'LongQueue', 'Closed')),
    ADD COLUMN entrance_state_at timestamptz,
    ADD COLUMN entrance_state_by uuid,
    ADD CONSTRAINT point_of_interest_entrance_state_whole CHECK (
        num_nonnulls(entrance_state, entrance_state_at, entrance_state_by) IN (0, 3)
        AND (entrance_state IS NULL OR type = 'Entrance'));
