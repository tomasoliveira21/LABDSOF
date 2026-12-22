package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.events.domain.Announcement;

public interface Announcements {
  record Boundary(Instant serverTime, long position) {}

  /** A missing notice tells an incremental reader to drop this ID. */
  record Change(UUID announcementId, Announcement notice) {}

  Boundary readBoundary(UUID eventId);
  List<Change> changes(UUID eventId, Long after, Boundary boundary);

  /** Serialize changes in one event through commit, returning the server time after taking the lock. */
  Instant lockForChange(UUID eventId);
  void insert(UUID eventId, Announcement notice);
  Optional<Announcement> findActive(UUID eventId, UUID id, Instant now);
  void update(UUID eventId, Announcement notice);
  boolean remove(UUID eventId, UUID id, Instant now);
}
