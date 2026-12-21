package pt.isep.labdsof.reports.application;

/** Port: the outbox table; called inside the business transaction (ADR-004 decision 3). */
public interface Outbox {

  void add(OutgoingEvent event);

  /**
   * The reporter leaves the events not published yet (spec US-05 D14 step 8): their {@code reporterUserId} becomes
   * empty, as for an anonymised report (D13). The number of events changed.
   */
  int forgetReporter(String userId);
}
