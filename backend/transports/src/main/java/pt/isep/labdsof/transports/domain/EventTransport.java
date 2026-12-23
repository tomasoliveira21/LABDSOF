package pt.isep.labdsof.transports.domain;

import java.util.List;

/**
 * What a member reads of the event's transport (spec US-39 D2): its options, in the order they were added, and the
 * names of the stops they name that were not removed (D6).
 */
public record EventTransport(List<ListedOption> options, List<StopName> stops) {}
