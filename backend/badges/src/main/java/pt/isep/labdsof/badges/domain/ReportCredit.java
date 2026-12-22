package pt.isep.labdsof.badges.domain;

import java.util.UUID;

/** The latest decision about one report, independent of delivery order. */
public record ReportCredit(UUID reportId, UUID userId, UUID eventId, long version, boolean confirmed) {}
