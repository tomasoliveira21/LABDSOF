package pt.isep.labdsof.events.domain;

import java.time.Instant;
import java.util.UUID;

/** An official plain-text notice in one event. The server assigns both identity and publication time. */
public record Announcement(UUID announcementId, String message, Instant publishedAt, Instant expiresAt) {

  public Announcement {
    if (message == null || message.isBlank() || message.length() > 500 || message.indexOf(0) >= 0
        || (expiresAt != null && !expiresAt.isAfter(publishedAt))) {
      throw new InvalidAnnouncementException();
    }
    message = message.strip();
  }
}
