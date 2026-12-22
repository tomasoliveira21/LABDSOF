package pt.isep.labdsof.transports.domain;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The checks a shuttle and a change of an option share (spec US-37 D4, D6): what the contract's lengths and bounds
 * cannot say. Every message is a fixed text, so a Problem's detail never carries the request's content.
 */
final class OptionFields {

  /** D4: the stops and departures one option may hold; the contract bounds them too, this holds if it changes. */
  static final int MAX_STOPS = 20;
  static final int MAX_DEPARTURES = 50;

  /**
   * The window a departure's time must fall in. The contract only says {@code date-time}, and Jackson accepts an
   * expanded ISO year such as {@code +300000-01-01T00:00:00Z}, which PostgreSQL's {@code timestamptz} cannot store
   * (it ends at 294276 AD) — a 500 from the INSERT instead of a 400 from here.
   */
  static final Instant EARLIEST_DEPARTURE = Instant.parse("2000-01-01T00:00:00Z");
  static final Instant LATEST_DEPARTURE = Instant.parse("9999-12-31T23:59:59Z");

  private OptionFields() {}

  /** The trimmed name, or null when there is none to keep (a bus route's name, D6). */
  static String name(String name, boolean required) {
    if (name == null) {
      if (required) {
        throw new InvalidTransportOptionException("The name is blank.");
      }
      return null;
    }
    if (name.isBlank()) {
      throw new InvalidTransportOptionException("The name is blank.");
    }
    // PostgreSQL cannot store NUL (a 500 otherwise), and no name of a shuttle needs a control character
    if (name.chars().anyMatch(Character::isISOControl)) {
      throw new InvalidTransportOptionException("The name has a control character.");
    }
    return name.strip();
  }

  /** The team's note on a status change, trimmed, or null when there is none (US-38 D3). */
  static String note(String note) {
    if (note == null) {
      return null;
    }
    if (note.isBlank()) {
      throw new InvalidTransportOptionException("The note is blank.");
    }
    if (note.chars().anyMatch(Character::isISOControl)) {
      throw new InvalidTransportOptionException("The note has a control character.");
    }
    return note.strip();
  }

  /** The stops, in the order they were sent, with no repeats; the ids themselves are checked against the copy (D5). */
  static List<UUID> stops(List<UUID> stopPoiIds) {
    if (stopPoiIds == null || stopPoiIds.isEmpty()) {
      return List.of();
    }
    if (stopPoiIds.size() > MAX_STOPS) {
      throw new InvalidTransportOptionException("The option has too many stops.");
    }
    // Not contains(null): an immutable list throws on it, and the contract's list may well be one
    if (stopPoiIds.stream().anyMatch(Objects::isNull)) {
      throw new InvalidTransportOptionException("A stop is missing its id.");
    }
    if (new HashSet<>(stopPoiIds).size() != stopPoiIds.size()) {
      throw new InvalidTransportOptionException("A stop is repeated.");
    }
    return List.copyOf(stopPoiIds);
  }

  /** The departures, each with a trimmed destination and a time, with no two the same (destination and time). */
  static List<Departure> departures(List<Departure> departures) {
    if (departures == null || departures.isEmpty()) {
      return List.of();
    }
    if (departures.size() > MAX_DEPARTURES) {
      throw new InvalidTransportOptionException("The option has too many departures.");
    }
    var seen = new HashSet<String>();
    var checked = departures.stream().map(departure -> checked(departure, seen)).toList();
    return List.copyOf(checked);
  }

  private static Departure checked(Departure departure, HashSet<String> seen) {
    if (departure == null) {
      throw new InvalidTransportOptionException("A departure is empty.");
    }
    var destination = destination(departure.destination());
    var scheduledAt = departure.scheduledAt();
    if (scheduledAt == null) {
      throw new InvalidTransportOptionException("A departure has no time.");
    }
    if (scheduledAt.isBefore(EARLIEST_DEPARTURE) || scheduledAt.isAfter(LATEST_DEPARTURE)) {
      throw new InvalidTransportOptionException("A departure's time is out of range.");
    }
    if (!seen.add(destination + "@" + scheduledAt)) {
      throw new InvalidTransportOptionException("A departure is repeated.");
    }
    // Never expectedAt: a delay is US-38's own operation, not something a request can set here
    return new Departure(destination, scheduledAt);
  }

  private static String destination(String destination) {
    if (destination == null || destination.isBlank()) {
      throw new InvalidTransportOptionException("A departure's destination is blank.");
    }
    if (destination.chars().anyMatch(Character::isISOControl)) {
      throw new InvalidTransportOptionException("A departure's destination has a control character.");
    }
    return destination.strip();
  }
}
