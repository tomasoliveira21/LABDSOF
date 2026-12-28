package pt.isep.labdsof.events.application;

import java.util.UUID;

/** Events to publish, stored with the business change; called inside the business transaction (ADR-004). */
public interface Outbox {

  void add(OutgoingEvent event);

  /** UserDeleted removes both pending and published attendance messages. */
  void deleteCheckIns(UUID userId);
}
