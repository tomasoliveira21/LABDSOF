package pt.isep.labdsof.authusers.adapters.in.web;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.authusers.adapters.in.web.generated.api.FriendsApi;
import pt.isep.labdsof.authusers.adapters.in.web.generated.model.Friend;
import pt.isep.labdsof.authusers.adapters.in.web.generated.model.FriendLink;
import pt.isep.labdsof.authusers.adapters.in.web.generated.model.FriendLinkOwner;
import pt.isep.labdsof.authusers.adapters.in.web.generated.model.FriendRelation;
import pt.isep.labdsof.authusers.adapters.in.web.generated.model.MyFriends;
import pt.isep.labdsof.authusers.application.FriendService;
import pt.isep.labdsof.authusers.application.Friendships;

/**
 * Friend links, requests and friendships, all of the token's account (US-61 D10, US-62 D1). Unlike the other
 * controllers it writes no log line: the request line and {@code FriendAudit} are all there is about friends (D17).
 */
@RestController
class FriendsController implements FriendsApi {

  private final FriendService service;

  FriendsController(FriendService service) {
    this.service = service;
  }

  @Override
  public ResponseEntity<MyFriends> getMyFriends() {
    var overview = service.overview(caller());
    var lists = overview.lists();
    return ResponseEntity.ok(new MyFriends(overview.linkCode(), friends(lists.friends()), friends(lists.received()),
        friends(lists.sent())));
  }

  @Override
  public ResponseEntity<FriendLink> createFriendLink() {
    return ResponseEntity.status(HttpStatus.CREATED).body(new FriendLink(service.renewLink(caller())));
  }

  @Override
  public ResponseEntity<FriendLinkOwner> openFriendLink(String code) {
    return ResponseEntity.ok(owner(service.open(caller(), code)));
  }

  @Override
  public ResponseEntity<FriendLinkOwner> sendFriendRequest(FriendLink friendLink) {
    var sent = service.send(caller(), friendLink.code());
    return ResponseEntity.status(sent.created() ? HttpStatus.CREATED : HttpStatus.OK).body(owner(sent.person()));
  }

  @Override
  public ResponseEntity<Void> acceptFriendRequest(UUID friendshipId) {
    service.accept(caller(), friendshipId);
    return ResponseEntity.noContent().build();
  }

  @Override
  public ResponseEntity<Void> declineFriendRequest(UUID friendshipId) {
    service.decline(caller(), friendshipId);
    return ResponseEntity.noContent().build();
  }

  @Override
  public ResponseEntity<Void> removeFriend(UUID friendshipId) {
    service.remove(caller(), friendshipId);
    return ResponseEntity.noContent().build();
  }

  private static UUID caller() {
    return TokenIdentity.current().userId();
  }

  private static List<Friend> friends(List<Friendships.Entry> entries) {
    return entries.stream().map(entry -> new Friend(entry.friendshipId(), entry.displayName())).toList();
  }

  private static FriendLinkOwner owner(FriendService.Person person) {
    return new FriendLinkOwner(person.displayName(), FriendRelation.fromValue(person.relation().name()));
  }
}
