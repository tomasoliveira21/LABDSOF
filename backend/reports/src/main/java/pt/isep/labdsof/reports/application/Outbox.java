package pt.isep.labdsof.reports.application;

/** Port: the outbox table; called inside the business transaction (ADR-004 decision 3). */
public interface Outbox {

  void add(OutgoingEvent event);

  /**
   * The reporter leaves the events not published yet (spec US-05 D14 step 8): their {@code reporterUserId} becomes
   * empty, as for an anonymised report (D13). The number of events changed.
   * Account-wide: the one deliberate exception to ADR-003's per-event filter (decision 3), run only by the
   * {@code UserDeleted} handler (decision 5), never from a member's request.
   */
  int forgetReporter(String userId);
}
