-- US-37 D2: the event's transport stops, copied from PointOfInterestChanged (API outline §7.4), so a shuttle can
-- name them. Only points of type TransportStop are stored, as team_copy keeps only what Transports decides with;
-- the position is the normalised one of the venue map (ADR-007), kept so US-39 can show a stop without asking
-- Events. A removed stop keeps its row with deleted = true, so a late older message cannot bring it back (D2).
CREATE TABLE transport_stop_copy (
    poi_id      uuid             PRIMARY KEY,
    event_id    uuid             NOT NULL,
    map_version integer          NOT NULL CONSTRAINT transport_stop_copy_map_version CHECK (map_version >= 1),
    name        text             NOT NULL CONSTRAINT transport_stop_copy_name
                                 CHECK (char_length(name) BETWEEN 1 AND 100 AND btrim(name) <> ''),
    x           double precision NOT NULL CONSTRAINT transport_stop_copy_x CHECK (x BETWEEN 0 AND 1),
    y           double precision NOT NULL CONSTRAINT transport_stop_copy_y CHECK (y BETWEEN 0 AND 1),
    deleted     boolean          NOT NULL,
    version     bigint           NOT NULL CONSTRAINT transport_stop_copy_version CHECK (version >= 1)
);
CREATE INDEX transport_stop_copy_by_event ON transport_stop_copy (event_id);
