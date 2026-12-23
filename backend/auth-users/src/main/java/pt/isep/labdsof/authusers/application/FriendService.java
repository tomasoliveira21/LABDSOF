package pt.isep.labdsof.authusers.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.authusers.application.FriendAudit.Refusal;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.Friendship;
import pt.isep.labdsof.authusers.domain.Relation;
import pt.isep.labdsof.authusers.domain.UserAccount;

/**
 * Friend links, requests and friendships (US-61, US-62). A write that gives an account something new locks the accounts
 * before any other row, {@code FOR SHARE} and in one fixed order (see {@code lockBoth}), and needs them
 * {@code Active} (D11). The transactions read committed, so each statement sees what was committed before it began.
 */
@Service
public class FriendService {

  /** What the page of the caller shows; {@code linkCode} is null until they create a link (D3, D10). */
  public record Overview(String linkCode, Friendships.Lists lists) {}

  /** The owner of a link as the one who reads it sees them: the name and nothing else (AC-5). */
  public record Person(String displayName, Relation relation) {}

  /** The answer to a request, and whether this call is what created it: {@code 201} when it did (D10). */
  public record Sent(Person person, boolean created) {}

  private final UserAccounts accounts;
  private final Friendships friendships;
  private final FriendLinks links;
  private final FriendCodes codes;
  private final FriendAudit audit;
  private final Clock clock;

  FriendService(UserAccounts accounts, Friendships friendships, FriendLinks links, FriendCodes codes,
      FriendAudit audit, Clock clock) {
    this.accounts = accounts;
    this.friendships = friendships;
    this.links = links;
    this.codes = codes;
    this.audit = audit;
    this.clock = clock;
  }

  /** The caller's link and lists; all empty for a caller with no account yet, as their memberships are (D10). */
  @Transactional(readOnly = true)
  public Overview overview(UUID userId) {
    var account = accounts.findById(userId);
    if (account.isEmpty()) {
      return new Overview(null, new Friendships.Lists(List.of(), List.of(), List.of()));
    }
    ActiveAccount.require(account.get());
    return new Overview(links.codeOf(userId).orElse(null), friendships.listFor(userId));
  }

  /** Creates the caller's link, or replaces it so the old one stops working (D3). */
  @Transactional
  public String renewLink(UUID userId) {
    requireActive(accounts.findById(userId));
    requireActive(accounts.lockShared(userId));
    var code = codes.next();
    var at = now();
    links.replace(userId, code, at);
    audit.linkCreated(userId, at);
    return code;
  }

  /** Whose link this is and what they are to the caller; it changes nothing (D15). */
  @Transactional(readOnly = true)
  public Person open(UUID userId, String code) {
    requireActive(accounts.findById(userId));
    var owner = links.ownerOf(code).flatMap(accounts::findById).filter(FriendService::isActive)
        .orElseThrow(() -> noLink(userId));
    var relation = owner.userId().equals(userId)
        ? Relation.Own
        : friendships.between(userId, owner.userId()).map(row -> row.relationFor(userId)).orElse(Relation.None);
    return new Person(owner.displayName(), relation);
  }

  /**
   * Asks the owner of the link to be a friend. Nothing is added when the two already have a row, and a request of
   * theirs is accepted by it (D6).
   */
  @Transactional
  public Sent send(UUID userId, String code) {
    requireActive(accounts.findById(userId));
    var ownerId = links.ownerOf(code).orElseThrow(() -> noLink(userId));
    if (ownerId.equals(userId)) {
      audit.refused(userId, Refusal.OWN_LINK, now());
      throw new OwnFriendLinkException();
    }
    var owner = lockBoth(userId, ownerId).orElseThrow(() -> noLink(userId));
    var name = owner.displayName();
    var at = now();
    while (true) {
      if (friendships.insertIfAbsent(Friendship.request(UUID.randomUUID(), userId, ownerId, at))) {
        audit.requestSent(userId, at);
        return new Sent(new Person(name, Relation.RequestSent), true);
      }
      var existing = friendships.between(userId, ownerId);
      if (existing.isEmpty()) {
        continue; // declined between the two statements: ask again (D11)
      }
      if (!existing.get().awaits(userId)) {
        return new Sent(new Person(name, existing.get().relationFor(userId)), false);
      }
      if (friendships.accept(existing.get().friendshipId(), userId, at)) {
        audit.accepted(userId, at);
        return new Sent(new Person(name, Relation.Friends), false);
      }
    }
  }

  /** Makes a request to the caller a friendship; accepting one already accepted is done too (D7). */
  @Transactional
  public void accept(UUID userId, UUID friendshipId) {
    requireActive(accounts.findById(userId));
    // Read without a lock to learn who asked: the two people of a row never change (D11)
    var request = friendships.find(friendshipId).filter(row -> row.addresseeId().equals(userId))
        .orElseThrow(() -> noRequest(userId));
    lockBoth(userId, request.requesterId()).orElseThrow(() -> noRequest(userId));
    var at = now();
    if (friendships.accept(friendshipId, userId, at)) {
      audit.accepted(userId, at);
      return;
    }
    // Answered meanwhile, or before: a friendship is what was asked for, no row is a decline
    friendships.find(friendshipId).filter(Friendship::isAccepted).orElseThrow(() -> noRequest(userId));
  }

  /** Deletes a request to the caller. It gives nobody anything, so it locks no account (D5, D11). */
  @Transactional
  public void decline(UUID userId, UUID friendshipId) {
    requireActive(accounts.findById(userId));
    if (!friendships.decline(friendshipId, userId)) {
      throw noRequest(userId);
    }
    audit.declined(userId, now());
  }

  /** Ends a friendship of the caller, whoever asked. It gives nobody anything: no account is locked (US-62 D2, D4). */
  @Transactional
  public void remove(UUID userId, UUID friendshipId) {
    requireActive(accounts.findById(userId));
    if (!friendships.remove(friendshipId, userId)) {
      audit.refused(userId, Refusal.FRIENDSHIP_UNAVAILABLE, now());
      throw new FriendshipNotFoundException();
    }
    audit.removed(userId, now());
  }

  /**
   * Locks the caller and the other person, and answers the other one when they are {@code Active} (D8, D11). The order
   * is that of {@code UUID.compareTo}, signed, not PostgreSQL's: do not pair it with an {@code ORDER BY user_id}.
   */
  private Optional<UserAccount> lockBoth(UUID userId, UUID otherId) {
    var locked = new HashMap<UUID, UserAccount>();
    Stream.of(userId, otherId).sorted()
        .forEach(id -> accounts.lockShared(id).ifPresent(account -> locked.put(id, account)));
    requireActive(Optional.ofNullable(locked.get(userId)));
    return Optional.ofNullable(locked.get(otherId)).filter(FriendService::isActive);
  }

  /** The caller's account, which must exist and be usable (D10, D11). */
  private static void requireActive(Optional<UserAccount> caller) {
    ActiveAccount.require(caller.orElseThrow(AccountUnavailableException::new));
  }

  private static boolean isActive(UserAccount account) {
    return account.status() == AccountStatus.Active;
  }

  private FriendLinkNotFoundException noLink(UUID userId) {
    audit.refused(userId, Refusal.LINK_UNAVAILABLE, now());
    return new FriendLinkNotFoundException();
  }

  private FriendRequestNotFoundException noRequest(UUID userId) {
    audit.refused(userId, Refusal.REQUEST_UNAVAILABLE, now());
    return new FriendRequestNotFoundException();
  }

  /** To the microsecond, as the database stores it. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
