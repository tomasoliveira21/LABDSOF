package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pt.isep.labdsof.events.domain.Announcement;

public interface Announcements {
  record Boundary(Instant serverTime, long position) {}

  Boundary readBoundary(UUID eventId);
  Instant publicationTime(UUID eventId);
  void insert(UUID eventId, Announcement notice);
  List<Announcement> active(UUID eventId, long after, Boundary boundary);
}
