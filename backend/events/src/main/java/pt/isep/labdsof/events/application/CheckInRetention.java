package pt.isep.labdsof.events.application;

import java.time.Duration;
import java.time.Instant;

/** NFR-19, privacy assessment §7. Both local copies expire together, including unpublished messages. */
public interface CheckInRetention {
  Duration PERIOD = Duration.ofDays(30);

  record Deleted(int attendances, int messages) {}

  Deleted deleteClosedThrough(Instant latestClosure);
}
