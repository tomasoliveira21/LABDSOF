package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.Friendship;

/** Fakes of the four ports of US-61 and US-62; the names and states of the people come from {@link InMemoryPorts}. */
final class InMemoryFriends implements Friendships, FriendLinks, FriendCodes, FriendAudit {

  /** A line of the audit: what happened, or the refusal, with who and when. */
  record Line(String event, UUID actorUserId, Instant at) {}

  private final InMemoryPorts ports;
  final Map<UUID, Friendship> rows = new LinkedHashMap<>();
  final Map<UUID, String> codes = new HashMap<>();
  final List<Line> lines = new ArrayList<>();
  /** The accounts that were locked when each write ran (US-61 D11). */
  final List<List<UUID>> lockedAtWrite = new ArrayList<>();
  /** The next inserts that meet a row which is gone by the time it is read (D11). */
  int insertsThatMeetADeclinedRow;
  /** When set, runs just before the next accept, as another call that committed there (D7). */
  Runnable beforeTheNextAccept;
  private int generated;

  InMemoryFriends(InMemoryPorts ports) {
    this.ports = ports;
  }

  @Override
  public String next() {
    return "code-%017d".formatted(++generated);
  }

  @Override
  public Optional<String> codeOf(UUID userId) {
    return Optional.ofNullable(codes.get(userId));
  }

  @Override
  public Optional<UUID> ownerOf(String code) {
    return codes.entrySet().stream().filter(link -> link.getValue().equals(code)).map(Map.Entry::getKey).findFirst();
  }

  @Override
  public void replace(UUID userId, String code, Instant at) {
    wrote();
    codes.put(userId, code);
  }

  @Override
  public Lists listFor(UUID userId) {
    Comparator<Friendship> newestFirst = Comparator.comparing(Friendship::requestedAt).reversed();
    Comparator<Friendship> byName = Comparator.comparing(row -> name(other(row, userId)).toLowerCase());
    return new Lists(entries(userId, Friendship::isAccepted, byName),
        entries(userId, row -> row.awaits(userId), newestFirst),
        entries(userId, row -> !row.isAccepted() && row.requesterId().equals(userId), newestFirst));
  }

  private List<Entry> entries(UUID userId, Predicate<Friendship> which, Comparator<Friendship> order) {
    return rows.values().stream()
        .filter(row -> row.requesterId().equals(userId) || row.addresseeId().equals(userId))
        .filter(which)
        .filter(row -> ports.accounts.get(other(row, userId)).status() == AccountStatus.Active)
        .sorted(order)
        .map(row -> new Entry(row.friendshipId(), name(other(row, userId))))
        .toList();
  }

  private static UUID other(Friendship row, UUID userId) {
    return row.requesterId().equals(userId) ? row.addresseeId() : row.requesterId();
  }

  private String name(UUID userId) {
    return ports.accounts.get(userId).displayName();
  }

  @Override
  public Optional<Friendship> find(UUID friendshipId) {
    return Optional.ofNullable(rows.get(friendshipId));
  }

  @Override
  public Optional<Friendship> between(UUID one, UUID other) {
    return rows.values().stream()
        .filter(row -> List.of(row.requesterId(), row.addresseeId()).containsAll(List.of(one, other)))
        .findFirst();
  }

  @Override
  public boolean insertIfAbsent(Friendship request) {
    wrote();
    if (insertsThatMeetADeclinedRow > 0) {
      insertsThatMeetADeclinedRow--;
      return false;
    }
    if (between(request.requesterId(), request.addresseeId()).isPresent()) {
      return false;
    }
    rows.put(request.friendshipId(), request);
    return true;
  }

  @Override
  public boolean accept(UUID friendshipId, UUID addresseeId, Instant at) {
    if (beforeTheNextAccept != null) {
      beforeTheNextAccept.run();
      beforeTheNextAccept = null;
    }
    wrote();
    var row = rows.get(friendshipId);
    if (row == null || !row.awaits(addresseeId)) {
      return false;
    }
    rows.put(friendshipId, new Friendship(friendshipId, row.requesterId(), addresseeId, row.requestedAt(), at));
    return true;
  }

  @Override
  public boolean decline(UUID friendshipId, UUID addresseeId) {
    wrote();
    var row = rows.get(friendshipId);
    return row != null && row.awaits(addresseeId) && rows.remove(friendshipId) != null;
  }

  @Override
  public boolean remove(UUID friendshipId, UUID userId) {
    wrote();
    var row = rows.get(friendshipId);
    return row != null && row.isAccepted() && List.of(row.requesterId(), row.addresseeId()).contains(userId)
        && rows.remove(friendshipId) != null;
  }

  private void wrote() {
    lockedAtWrite.add(List.copyOf(ports.lockedAccounts));
  }

  @Override
  public void linkCreated(UUID actorUserId, Instant at) {
    lines.add(new Line("linkCreated", actorUserId, at));
  }

  @Override
  public void requestSent(UUID actorUserId, Instant at) {
    lines.add(new Line("requestSent", actorUserId, at));
  }

  @Override
  public void accepted(UUID actorUserId, Instant at) {
    lines.add(new Line("accepted", actorUserId, at));
  }

  @Override
  public void declined(UUID actorUserId, Instant at) {
    lines.add(new Line("declined", actorUserId, at));
  }

  @Override
  public void removed(UUID actorUserId, Instant at) {
    lines.add(new Line("removed", actorUserId, at));
  }

  @Override
  public void refused(UUID actorUserId, Refusal refusal, Instant at) {
    lines.add(new Line(refusal.name(), actorUserId, at));
  }
}
