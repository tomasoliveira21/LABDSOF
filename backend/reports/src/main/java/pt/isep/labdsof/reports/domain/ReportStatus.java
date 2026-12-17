package pt.isep.labdsof.reports.domain;

/**
 * The states of a community report (domain model, ReportStatus). US-47 makes Pending reports only; the other
 * transitions are US-49 to US-53 (spec US-47 D8).
 */
// The constants are the contract values (API, events, database), so they keep its PascalCase.
@SuppressWarnings("java:S115")
public enum ReportStatus { Pending, Confirmed, Rejected, Expired, Resolved, Unconfirmed }
