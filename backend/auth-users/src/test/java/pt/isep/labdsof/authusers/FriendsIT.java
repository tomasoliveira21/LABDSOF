package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US-61: friend links, requests and friendships through the real HTTP path, on a real PostgreSQL. */
class FriendsIT extends IntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String FRIENDS = "/api/v1/me/friends";
  private static final String LINK = "/api/v1/me/friend-link";
  private static final String LINKS = "/api/v1/me/friend-links";
  private static final String REQUESTS = "/api/v1/me/friend-requests";
  /** Well formed, and never a code of any link: the generator of the service is random. */
  private static final String UNKNOWN_CODE = "A".repeat(22);

  private final UUID rita = UUID.randomUUID();
  private final UUID bruno = UUID.randomUUID();
  private final UUID carla = UUID.randomUUID();

  private void seedPeople() {
    seedAccount(rita, "Rita Participante");
    seedAccount(bruno, "Bruno Amigo");
    seedAccount(carla, "Carla Estranha");
  }

  private HttpResponse<String> call(String method, String path, UUID user, String body) {
    return new ApiClient(port).send(method, path, "Bearer " + JWKS.valid(user.toString()), body);
  }

  private static JsonNode body(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).isEqualTo(status);
    return JSON.readTree(response.body());
  }

  private String createLink(UUID owner) {
    return body(call("POST", LINK, owner, null), 201).path("code").asString();
  }

  private HttpResponse<String> open(UUID user, String code) {
    return call("GET", LINKS + "?code=" + code, user, null);
  }

  private HttpResponse<String> send(UUID user, String code) {
    return call("POST", REQUESTS, user, "{\"code\":\"" + code + "\"}");
  }

  private HttpResponse<String> accept(UUID user, String friendshipId) {
    return call("POST", REQUESTS + "/" + friendshipId + "/accept", user, null);
  }

  private HttpResponse<String> decline(UUID user, String friendshipId) {
    return call("POST", REQUESTS + "/" + friendshipId + "/decline", user, null);
  }

  private HttpResponse<String> remove(UUID user, String friendshipId) {
    return call("DELETE", FRIENDS + "?friendshipId=" + friendshipId, user, null);
  }

  /** Bruno asks Rita through her link and she accepts; answers the friendship. */
  private String makeFriends(String ritaCode) {
    send(bruno, ritaCode);
    var friendshipId = firstId(rita, "received");
    assertThat(accept(rita, friendshipId).statusCode()).isEqualTo(204);
    return friendshipId;
  }

  private JsonNode mine(UUID user) {
    return body(call("GET", FRIENDS, user, null), 200);
  }

  private List<String> names(UUID user, String list) {
    return mine(user).path(list).valueStream().map(entry -> entry.path("displayName").asString()).toList();
  }

  private String firstId(UUID user, String list) {
    return mine(user).path(list).path(0).path("friendshipId").asString();
  }

  private void assertEmptyLists(UUID user) {
    var lists = mine(user);
    assertThat(lists.path("friends")).isEmpty();
    assertThat(lists.path("received")).isEmpty();
    assertThat(lists.path("sent")).isEmpty();
  }

  private void assertPerson(HttpResponse<String> response, int status, String name, String relation) {
    var person = body(response, status);
    assertThat(person.path("displayName").asString()).isEqualTo(name);
    assertThat(person.path("relation").asString()).isEqualTo(relation);
  }

  /** The stored row or rows of the two, as text, so that "unchanged" covers every column. */
  private List<String> rows(UUID one, UUID other) {
    return jdbc.sql("""
        SELECT CAST(f AS text) FROM friendship f
        WHERE (requester_id = :one AND addressee_id = :other) OR (requester_id = :other AND addressee_id = :one)
        """).param("one", one).param("other", other).query(String.class).list();
  }

  private void setStatus(UUID user, String status) {
    jdbc.sql("UPDATE user_account SET status = :status WHERE user_id = :id")
        .param("status", status).param("id", user).update();
  }

  @Test
  @DisplayName("US-61 D3 an account that never created a link has no linkCode and empty lists")
  void noLinkUntilItIsCreated() {
    seedPeople();

    var before = mine(rita);
    assertThat(before.has("linkCode")).isFalse();
    assertEmptyLists(rita);

    var code = createLink(rita);

    assertThat(code).matches("[A-Za-z0-9_-]{22}");
    assertThat(mine(rita).path("linkCode").asString()).isEqualTo(code);
  }

  @Test
  @DisplayName("US-61 AC-1 a request sent by a link and accepted puts each in the other's friend list")
  void anAcceptedRequestMakesFriends() {
    seedPeople();
    var code = createLink(rita);

    assertPerson(open(bruno, code), 200, "Rita Participante", "None");
    assertEmptyLists(rita);
    assertPerson(send(bruno, code), 201, "Rita Participante", "RequestSent");
    assertPerson(open(bruno, code), 200, "Rita Participante", "RequestSent");
    assertThat(names(rita, "received")).containsExactly("Bruno Amigo");
    assertThat(names(bruno, "sent")).containsExactly("Rita Participante");

    assertThat(accept(rita, firstId(rita, "received")).statusCode()).isEqualTo(204);

    assertThat(names(rita, "friends")).containsExactly("Bruno Amigo");
    assertThat(names(bruno, "friends")).containsExactly("Rita Participante");
    assertThat(names(rita, "received")).isEmpty();
    assertThat(names(bruno, "sent")).isEmpty();
    assertPerson(open(bruno, code), 200, "Rita Participante", "Friends");
  }

  @Test
  @DisplayName("US-61 AC-2 a declined request leaves neither in the other's list")
  void aDeclinedRequestLeavesNothing() {
    seedPeople();
    var code = createLink(rita);
    assertPerson(send(bruno, code), 201, "Rita Participante", "RequestSent");

    assertThat(decline(rita, firstId(rita, "received")).statusCode()).isEqualTo(204);

    assertEmptyLists(rita);
    assertEmptyLists(bruno);
    assertThat(rows(rita, bruno)).isEmpty();
  }

  @Test
  @DisplayName("US-61 AC-3 a replaced link and an unknown one are the same 404, with no name and nothing sent")
  void aReplacedLinkIsAsUnknown() {
    seedPeople();
    var old = createLink(rita);
    var code = createLink(rita);

    var replaced = open(bruno, old);
    var unknown = open(bruno, UNKNOWN_CODE);
    var sent = send(bruno, old);

    ApiClient.assertProblem(replaced, 404, "Rita", old);
    ApiClient.assertProblem(unknown, 404, "Rita", UNKNOWN_CODE);
    ApiClient.assertProblem(sent, 404, "Rita", old);
    ApiClient.assertProblem(send(bruno, UNKNOWN_CODE), 404, UNKNOWN_CODE);
    assertThat(ApiClient.json(replaced).get("detail")).isEqualTo(ApiClient.json(unknown).get("detail"))
        .isEqualTo("Friend link not found.");
    assertThat(rows(rita, bruno)).isEmpty();
    assertPerson(open(bruno, code), 200, "Rita Participante", "None");
  }

  @Test
  @DisplayName("US-61 D3 replacing a link stops the old code and keeps the friends and the requests")
  void replacingALinkKeepsFriendsAndRequests() {
    seedPeople();
    var old = createLink(rita);
    send(bruno, old);
    accept(rita, firstId(rita, "received"));
    send(carla, old);

    var code = createLink(rita);

    assertThat(code).isNotEqualTo(old);
    assertThat(mine(rita).path("linkCode").asString()).isEqualTo(code);
    ApiClient.assertProblem(open(bruno, old), 404, old);
    assertPerson(open(bruno, code), 200, "Rita Participante", "Friends");
    assertThat(names(rita, "friends")).containsExactly("Bruno Amigo");
    assertThat(names(rita, "received")).containsExactly("Carla Estranha");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"abcdefghijklmnopqrstu", "abcdefghijklmnopqrstuvw", "abcdefghij.lmnopqrstuv",
      "abcdefghij+lmnopqrstuv"})
  @DisplayName("US-61 D10 a code that is not 22 base64url characters is a 400 that never quotes it")
  void aMalformedCodeIsRefused(String code) {
    seedPeople();

    // A plus sign is a space in a query string, which is as malformed
    ApiClient.assertProblem(open(bruno, code), 400, code);
    ApiClient.assertProblem(send(bruno, code), 400, code);
  }

  @Test
  @DisplayName("US-61 D6 my own link opens as Own, and a request sent to it is a 422 that stores nothing")
  void myOwnLink() {
    seedPeople();
    var code = createLink(rita);

    assertPerson(open(rita, code), 200, "Rita Participante", "Own");
    var sent = send(rita, code);

    ApiClient.assertProblem(sent, 422, code);
    assertThat(ApiClient.json(sent).get("detail")).isEqualTo("This is your own friend link.");
    assertThat(rows(rita, rita)).isEmpty();
    assertEmptyLists(rita);
  }

  @Test
  @DisplayName("US-61 D6 the same request again, pending or already accepted, is a 200 and changes nothing")
  void sendingAgainChangesNothing() {
    seedPeople();
    var code = createLink(rita);
    send(bruno, code);
    var pending = rows(rita, bruno);

    assertPerson(send(bruno, code), 200, "Rita Participante", "RequestSent");

    assertThat(rows(rita, bruno)).isEqualTo(pending).hasSize(1);
    accept(rita, firstId(rita, "received"));
    var friends = rows(rita, bruno);

    assertPerson(send(bruno, code), 200, "Rita Participante", "Friends");

    assertThat(rows(rita, bruno)).isEqualTo(friends).hasSize(1);
  }

  @Test
  @DisplayName("US-61 D6 sending to someone who already asked me accepts their request, in the same row")
  void sendingToWhoAskedMeAccepts() {
    seedPeople();
    var ritaCode = createLink(rita);
    var brunoCode = createLink(bruno);
    send(bruno, ritaCode);
    var friendshipId = firstId(rita, "received");
    assertPerson(open(rita, brunoCode), 200, "Bruno Amigo", "RequestReceived");

    assertPerson(send(rita, brunoCode), 200, "Bruno Amigo", "Friends");

    assertThat(rows(rita, bruno)).hasSize(1);
    assertThat(firstId(rita, "friends")).isEqualTo(friendshipId);
    assertThat(firstId(bruno, "friends")).isEqualTo(friendshipId);
  }

  @Test
  @DisplayName("US-61 D7 accepting twice is 204 both times")
  void acceptingTwice() {
    seedPeople();
    send(bruno, createLink(rita));
    var friendshipId = firstId(rita, "received");

    assertThat(accept(rita, friendshipId).statusCode()).isEqualTo(204);
    var accepted = rows(rita, bruno);
    assertThat(accept(rita, friendshipId).statusCode()).isEqualTo(204);

    assertThat(rows(rita, bruno)).isEqualTo(accepted);
  }

  @Test
  @DisplayName("US-61 D7 declining twice, or after accepting, is 404, and the friendship stays")
  void decliningWhatIsNoLongerARequest() {
    seedPeople();
    var code = createLink(rita);
    send(bruno, code);
    var declined = firstId(rita, "received");
    assertThat(decline(rita, declined).statusCode()).isEqualTo(204);

    ApiClient.assertProblem(decline(rita, declined), 404);
    ApiClient.assertProblem(accept(rita, declined), 404);

    send(carla, code);
    var accepted = firstId(rita, "received");
    assertThat(accept(rita, accepted).statusCode()).isEqualTo(204);

    var response = decline(rita, accepted);

    ApiClient.assertProblem(response, 404);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Friend request not found.");
    assertThat(names(rita, "friends")).containsExactly("Carla Estranha");
    assertThat(names(carla, "friends")).containsExactly("Rita Participante");
  }

  @Test
  @DisplayName("US-61 D5 a declined request can be asked again with the same link")
  void aDeclinedRequestCanBeAskedAgain() {
    seedPeople();
    var code = createLink(rita);
    send(bruno, code);
    var first = firstId(rita, "received");
    decline(rita, first);

    assertPerson(send(bruno, code), 201, "Rita Participante", "RequestSent");

    assertThat(names(rita, "received")).containsExactly("Bruno Amigo");
    assertThat(firstId(rita, "received")).isNotEqualTo(first);
  }

  @Test
  @DisplayName("US-61 AC-4 the sender and a third account get the same 404 as an unknown request, and nothing changes")
  void onlyTheAddresseeAnswers() {
    seedPeople();
    send(bruno, createLink(rita));
    var friendshipId = firstId(rita, "received");
    var before = rows(rita, bruno);

    var unknown = accept(carla, UUID.randomUUID().toString());
    ApiClient.assertProblem(unknown, 404);
    for (var user : List.of(bruno, carla)) {
      for (var response : List.of(accept(user, friendshipId), decline(user, friendshipId))) {
        ApiClient.assertProblem(response, 404);
        assertThat(ApiClient.json(response).get("detail")).isEqualTo(ApiClient.json(unknown).get("detail"));
      }
    }

    assertThat(rows(rita, bruno)).isEqualTo(before);
    assertThat(names(rita, "received")).containsExactly("Bruno Amigo");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"DeletionPending", "Disabled"})
  @DisplayName("US-61 D8 a person who is not Active is in no list and behind no link; their request can be declined")
  void aPersonWhoIsNotActive(String status) {
    seedPeople();
    var ritaCode = createLink(rita);
    var brunoCode = createLink(bruno);
    var carlaCode = createLink(carla);
    send(bruno, ritaCode);
    var request = firstId(rita, "received");
    send(rita, carlaCode);
    accept(carla, firstId(carla, "received"));

    setStatus(bruno, status);
    setStatus(carla, status);

    assertEmptyLists(rita);
    ApiClient.assertProblem(open(rita, brunoCode), 404, "Bruno", brunoCode);
    ApiClient.assertProblem(send(rita, brunoCode), 404, "Bruno", brunoCode);
    ApiClient.assertProblem(accept(rita, request), 404);
    assertThat(rows(rita, bruno)).hasSize(1);
    assertThat(decline(rita, request).statusCode()).isEqualTo(204);
    assertThat(rows(rita, bruno)).isEmpty();
  }

  @Test
  @DisplayName("US-61 D8 a friend who changes their name is shown with the new one at the next read")
  void aNewNameShowsAtOnce() {
    seedPeople();
    send(bruno, createLink(rita));
    accept(rita, firstId(rita, "received"));

    jdbc.sql("UPDATE user_account SET display_name = 'Bruno Novo' WHERE user_id = :id").param("id", bruno).update();

    assertThat(names(rita, "friends")).containsExactly("Bruno Novo");
  }

  @Test
  @DisplayName("US-61 D10 a token with no account yet reads empty lists and gets 401 from every other operation")
  void aCallerWithNoAccount() {
    seedPeople();
    var code = createLink(rita);
    var stranger = UUID.randomUUID();
    var request = UUID.randomUUID().toString();

    var lists = mine(stranger);
    assertThat(lists.has("linkCode")).isFalse();
    assertEmptyLists(stranger);
    for (var response : List.of(call("POST", LINK, stranger, null), open(stranger, code), send(stranger, code),
        accept(stranger, request), decline(stranger, request), remove(stranger, request))) {
      ApiClient.assertProblem(response, 401, code);
    }
  }

  @Test
  @DisplayName("US-61 AC-5 the answers hold a name and nothing else about the other person")
  void theAnswersHoldANameOnly() {
    seedPeople();
    var link = call("POST", LINK, rita, null);
    var code = body(link, 201).path("code").asString();
    var opened = open(bruno, code);
    var sent = send(bruno, code);
    var received = call("GET", FRIENDS, rita, null);
    var senderPending = call("GET", FRIENDS, bruno, null);
    accept(rita, firstId(rita, "received"));
    var friends = call("GET", FRIENDS, rita, null);
    var senderFriends = call("GET", FRIENDS, bruno, null);

    assertThat(ApiClient.json(link)).containsOnlyKeys("code");
    assertThat(ApiClient.json(opened)).containsOnlyKeys("displayName", "relation");
    assertThat(ApiClient.json(sent)).containsOnlyKeys("displayName", "relation");
    assertThat(ApiClient.json(received)).containsOnlyKeys("linkCode", "friends", "received", "sent");
    assertThat(ApiClient.json(senderPending)).containsOnlyKeys("friends", "received", "sent");
    for (var entry : List.of(entry(received, "received"), entry(senderPending, "sent"), entry(friends, "friends"),
        entry(senderFriends, "friends"))) {
      assertThat(entry.keySet()).containsExactlyInAnyOrder("friendshipId", "displayName");
    }
    for (var response : List.of(opened, sent, senderPending, senderFriends)) {
      assertThat(response.body()).doesNotContain(rita.toString(), rita + "@farol.test");
    }
    for (var response : List.of(received, friends)) {
      assertThat(response.body()).doesNotContain(bruno.toString(), bruno + "@farol.test");
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> entry(HttpResponse<String> response, String list) {
    var entries = (List<Map<String, Object>>) ApiClient.json(response).get(list);
    assertThat(entries).hasSize(1);
    return entries.get(0);
  }

  @Test
  @DisplayName("US-62 AC-1 whoever of the two removes the friend, neither is in the other's list, and the rest stays")
  void aRemovedFriendIsInNeitherList() {
    seedPeople();
    var code = createLink(rita);
    send(carla, code);
    accept(rita, firstId(rita, "received"));
    var withCarla = rows(rita, carla);

    for (var actor : List.of(rita, bruno)) {
      var response = remove(actor, makeFriends(code));

      assertThat(response.statusCode()).isEqualTo(204);
      assertThat(response.body()).isEmpty();
      assertThat(names(rita, "friends")).containsExactly("Carla Estranha");
      assertEmptyLists(bruno);
      assertThat(rows(rita, bruno)).isEmpty();
      assertPerson(open(bruno, code), 200, "Rita Participante", "None");
    }
    assertThat(rows(rita, carla)).isEqualTo(withCarla);
  }

  @Test
  @DisplayName("US-62 AC-2 a third account gets the same 404 as an unknown id or a second removal, and nothing changes")
  void onlyTheTwoFriendsRemoveTheirFriendship() {
    seedPeople();
    var friendshipId = makeFriends(createLink(rita));
    var before = rows(rita, bruno);

    for (var response : List.of(remove(carla, friendshipId), remove(rita, UUID.randomUUID().toString()))) {
      ApiClient.assertProblem(response, 404);
      assertThat(ApiClient.json(response).get("detail")).isEqualTo("Friendship not found.");
    }
    assertThat(rows(rita, bruno)).isEqualTo(before).hasSize(1);

    assertThat(remove(bruno, friendshipId).statusCode()).isEqualTo(204);
    for (var user : List.of(rita, bruno)) {
      ApiClient.assertProblem(remove(user, friendshipId), 404);
    }
  }

  @Test
  @DisplayName("US-62 D3 a request still pending is a 404 for its sender and for the person asked, and stays")
  void aPendingRequestIsNotRemoved() {
    seedPeople();
    send(bruno, createLink(rita));
    var request = firstId(rita, "received");
    var before = rows(rita, bruno);

    for (var user : List.of(rita, bruno)) {
      ApiClient.assertProblem(remove(user, request), 404);
    }

    assertThat(rows(rita, bruno)).isEqualTo(before).hasSize(1);
  }

  @Test
  @DisplayName("US-62 D1 no id, or one that is not a UUID, is a 400 that changes nothing")
  void aMissingOrMalformedIdIsRefused() {
    seedPeople();
    makeFriends(createLink(rita));

    ApiClient.assertProblem(call("DELETE", FRIENDS, rita, null), 400);
    ApiClient.assertProblem(remove(rita, ""), 400);
    ApiClient.assertProblem(remove(rita, "not-a-uuid"), 400);

    assertThat(names(rita, "friends")).containsExactly("Bruno Amigo");
  }

  @Test
  @DisplayName("US-62 D5 a removed friend can ask again with a link that works, and has to be accepted")
  void aRemovedFriendCanAskAgain() {
    seedPeople();
    var code = createLink(rita);
    var removed = makeFriends(code);
    remove(rita, removed);

    assertPerson(send(bruno, code), 201, "Rita Participante", "RequestSent");

    assertThat(firstId(rita, "received")).isNotEqualTo(removed);
    assertThat(names(rita, "friends")).isEmpty();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"DeletionPending", "Disabled"})
  @DisplayName("US-62 D3 a friend whose account is not Active can be removed with an id read before")
  void aFriendWhoIsNotActiveCanBeRemoved(String status) {
    seedPeople();
    var friendshipId = makeFriends(createLink(rita));
    setStatus(bruno, status);

    assertThat(remove(rita, friendshipId).statusCode()).isEqualTo(204);

    assertThat(rows(rita, bruno)).isEmpty();
  }
}
