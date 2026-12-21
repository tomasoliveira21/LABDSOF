package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pt.isep.labdsof.events.domain.Announcement;

public interface Announcements {
  /** Take a cut of this event's feed that no uncommitted publication can fall behind. */
  Instant readBoundary(UUID eventId);
  Instant publicationTime(UUID eventId);
  void insert(UUID eventId, Announcement notice);
  List<Announcement> active(UUID eventId, Instant since, Instant before);
}
