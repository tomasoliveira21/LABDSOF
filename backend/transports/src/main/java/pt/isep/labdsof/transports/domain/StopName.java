package pt.isep.labdsof.transports.domain;

import java.util.UUID;

/** The name of a transport stop an option names, for the event's list (spec US-39 D6). */
public record StopName(UUID poiId, String name) {}
