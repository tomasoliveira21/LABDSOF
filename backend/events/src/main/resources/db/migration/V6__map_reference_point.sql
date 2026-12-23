-- #251 (ADR-007 decision 6): the three reference points of a map version, a place on the image and its latitude
-- and longitude. None until a member with Map.Edit sets them; never copied to a new version. The bounds are those
-- of the spec US-23 AC-2 D4; a PUT upserts the three rows by position (D5).
CREATE TABLE map_reference_point (
    event_id    uuid             NOT NULL,
    map_version integer          NOT NULL,
    position    smallint         NOT NULL CONSTRAINT map_reference_point_position CHECK (position BETWEEN 1 AND 3),
    x           double precision NOT NULL CONSTRAINT map_reference_point_x CHECK (x BETWEEN 0 AND 1),
    y           double precision NOT NULL CONSTRAINT map_reference_point_y CHECK (y BETWEEN 0 AND 1),
    latitude    double precision NOT NULL CONSTRAINT map_reference_point_latitude CHECK (latitude BETWEEN -90 AND 90),
    longitude   double precision NOT NULL
        CONSTRAINT map_reference_point_longitude CHECK (longitude BETWEEN -180 AND 180),
    updated_at  timestamptz      NOT NULL,
    updated_by  uuid             NOT NULL,
    PRIMARY KEY (event_id, map_version, position),
    CONSTRAINT map_reference_point_map_version FOREIGN KEY (event_id, map_version)
        REFERENCES venue_map_version (event_id, version)
);
