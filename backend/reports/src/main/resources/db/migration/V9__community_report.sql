-- US-47 (#105, spec D1, D2, D8): the community reports, as API outline §4 and the domain model describe them.
-- V9, not V8, so this does not clash with the V8 of PR #275.
-- No free text: a type, a point on a map version and a time. reporter_id is never returned (D4).
CREATE TABLE community_report (
    id                uuid PRIMARY KEY,
    event_id          uuid        NOT NULL,
    reporter_id       text        NOT NULL,
    client_request_id uuid        NOT NULL,
    -- The codes of features.md §6.1, confirmed on 21 November 2026
    type              text        NOT NULL CHECK (type IN ('QueueAtEntrance', 'CrowdedArea', 'WcProblem', 'NoWater',
                                                           'Hazard', 'TransportProblem', 'WrongInformation')),
    map_version       integer     NOT NULL CHECK (map_version >= 1),
    x                 double precision NOT NULL CHECK (x BETWEEN 0 AND 1),
    y                 double precision NOT NULL CHECK (y BETWEEN 0 AND 1),
    -- The six states of the domain model's ReportStatus; US-47 writes Pending only (D8)
    status            text        NOT NULL CHECK (status IN ('Pending', 'Confirmed', 'Rejected', 'Expired',
                                                             'Resolved', 'Unconfirmed')),
    submitted_at      timestamptz NOT NULL,
    updated_at        timestamptz NOT NULL,
    -- Null for Hazard and WrongInformation: until the team closes them (decision 2 of 15 December 2026)
    expires_at        timestamptz,
    -- A retry with the same clientRequestId returns the saved report (API outline §10.1 D12, D7)
    CONSTRAINT community_report_client_request UNIQUE (event_id, reporter_id, client_request_id)
);

-- The live list reads an event's reports by type and by change (D3, D5)
CREATE INDEX community_report_event_updated ON community_report (event_id, updated_at);

-- Local copy of EventChanged (Events): only what Reports needs, the status (D6).
CREATE TABLE event_copy (
    event_id uuid   PRIMARY KEY,
    status   text   NOT NULL CHECK (status IN ('Draft', 'Published', 'Suspended', 'Closed')),
    version  bigint NOT NULL CHECK (version >= 1)
);
