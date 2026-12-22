package pt.isep.labdsof.events.domain;

import java.time.Instant;
import java.util.UUID;

/** An official plain-text notice in one event. The server assigns both identity and publication time. */
public record Announcement(UUID announcementId, String message, Instant publishedAt, Instant expiresAt, Instant editedAt) {

  public Announcement(UUID announcementId, String message, Instant publishedAt, Instant expiresAt) {
    this(announcementId, message, publishedAt, expiresAt, null);
  }

  public Announcement edit(String text, Instant expiry, boolean clearExpiry, Instant now) {
    if (expiry != null && (clearExpiry || !expiry.isAfter(now))) {
      throw new InvalidAnnouncementException();
    }
    var end = clearExpiry || expiry != null ? expiry : expiresAt;
    return new Announcement(announcementId, text, publishedAt, end, now);
  }

  public Announcement {
    if (message == null || message.isBlank() || message.length() > 500 || message.indexOf(0) >= 0
        || (expiresAt != null && !expiresAt.isAfter(publishedAt))) {
      throw new InvalidAnnouncementException();
    }
    message = message.strip();
  }
}
