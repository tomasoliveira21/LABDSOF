package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/**
 * The two map reads over HTTP with signed tokens, the real database and the real volume (US-21): what a
 * participant sees when they open the venue map, and that everyone else sees the same {@code 404}.
 *
 * <p>These are the first tests named after this story. The reads themselves reached {@code main} under
 * <a href="https://github.com/tomasoliveira21/LABDSOF/pull/274">#274</a>, so this adds no production code —
 * only the evidence the Definition of Done asks for (spec D1). The use case's own rules are pinned by
 * {@code MapReaderTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class ReadVenueMapIT extends IntegrationTest {

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String currentPath(Object eventId) {
    return "/api/v1/events/" + eventId + "/map-versions/current";
  }

  private static String imagePath(Object eventId, Object version) {
    return "/api/v1/events/" + eventId + "/map-versions/" + version + "/image";
  }

  private static byte[] png() {
    var bytes = new ByteArrayOutputStream();
    try {
      ImageIO.write(new BufferedImage(800, 470, BufferedImage.TYPE_INT_RGB), "png", bytes);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return bytes.toByteArray();
  }

  private UUID published() {
    return insertEvent("Published", null, "map-" + UUID.randomUUID());
  }

  private record Mapped(UUID eventId, UUID admin) {}

  /**
   * An event in {@code status} with a map on version 1. The upload cannot be the last step: a suspended or closed
   * event takes no map (US-19 D6), so the map goes on while the event still accepts changes and the status is set
   * afterwards. A draft carries no join code, which {@code event_join_code_once_published} enforces.
   */
  private Mapped mapped(EventStatus status) {
    var draft = status == EventStatus.Draft;
    var eventId = insertEvent(draft ? "Draft" : "Published", null,
        draft ? null : "map-" + UUID.randomUUID());
    var sofia = admin(eventId);
    upload(eventId, sofia);
    if (status != EventStatus.Draft && status != EventStatus.Published) {
      jdbc.sql("UPDATE event SET status = :status, previous_status = :previous WHERE event_id = :id")
          .param("status", status.name())
          .param("previous", status == EventStatus.Suspended ? "Published" : null)
          .param("id", eventId).update();
    }
    return new Mapped(eventId, sofia);
  }

  private UUID admin(UUID eventId) {
    var user = UUID.randomUUID();
    member(eventId, user, Role.EventAdmin, Status.Active, 1);
    return user;
  }

  private UUID participant(UUID eventId) {
    var user = UUID.randomUUID();
    member(eventId, user, Role.RegularUser, Status.Active, 1);
    return user;
  }

  /** The real upload, so the row and the file on the volume agree exactly as they do in the deployment. */
  private int upload(UUID eventId, UUID user) {
    var response = api().upload("/api/v1/events/" + eventId + "/map-versions", JWKS.valid(user.toString()),
        ApiClient.Part.file(png()));
    assertThat(response.statusCode()).isEqualTo(201);
    return (Integer) ApiClient.json(response).get("version");
  }

  private HttpResponse<String> readMap(Object eventId, UUID user) {
    return api().get(currentPath(eventId), JWKS.valid(user.toString()));
  }

  private HttpResponse<String> readImage(Object eventId, Object version, UUID user) {
    return api().get(imagePath(eventId, version), JWKS.valid(user.toString()));
  }

  private UUID insertPoint(UUID eventId, int mapVersion, String type, String name, double x, double y,
      boolean deleted) {
    var poiId = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO point_of_interest (poi_id, event_id, map_version, type, name, x, y, deleted_at, version,
                                       updated_at, updated_by)
        VALUES (:id, :event, :version, :type, :name, :x, :y, :deleted, 1, now(), :by)
        """).param("id", poiId).param("event", eventId).param("version", mapVersion).param("type", type)
        .param("name", name).param("x", x).param("y", y)
        .param("deleted", deleted ? Timestamp.from(Instant.now()) : null)
        .param("by", UUID.randomUUID()).update();
    return poiId;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> points(HttpResponse<String> response) {
    return (List<Map<String, Object>>) ApiClient.json(response).get("pointsOfInterest");
  }

  @Test
  @DisplayName("US-21 AC-1 a participant opens the map and sees the current version with every point, its type "
      + "and its name")
  void aParticipantSeesTheCurrentVersionWithItsPoints() {
    var event = published();
    var sofia = admin(event);
    upload(event, sofia);
    var rita = participant(event);
    insertPoint(event, 1, "Entrance", "Entrada principal", 0.1, 0.2);
    insertPoint(event, 1, "FirstAid", "Posto medico", 0.25, 0.5);
    insertPoint(event, 1, "TransportStop", "Paragem do Marques", 1, 0);

    var response = readMap(event, rita);

    assertThat(response.statusCode()).isEqualTo(200);
    var body = ApiClient.json(response);
    assertThat(body.keySet()).containsExactlyInAnyOrder("version", "uploadedAt", "pointsOfInterest",
        "referencePoints");
    assertThat(body).containsEntry("version", 1);
    assertThat(body.get("uploadedAt")).asString().isNotBlank();
    assertThat(points(response)).hasSize(3)
        .allSatisfy(point -> assertThat(point.keySet())
            .containsExactlyInAnyOrder("poiId", "type", "name", "position"));
    // The page picks the icon from the type; the API answers the code (spec D2)
    assertThat(points(response)).extracting(point -> point.get("type"), point -> point.get("name"))
        .containsExactlyInAnyOrder(tuple("Entrance", "Entrada principal"), tuple("FirstAid", "Posto medico"),
            tuple("TransportStop", "Paragem do Marques"));
    assertThat(points(response)).extracting(point -> point.get("position"))
        .contains(Map.of("x", 0.1, "y", 0.2), Map.of("x", 1.0, "y", 0.0));
    assertThat(points(response)).allSatisfy(point ->
        assertThat(point.get("poiId")).asString().isNotBlank());
  }

  @Test
  @DisplayName("US-21 AC-1 a map with no points is the map, with an empty list")
  void aMapWithNoPointsIsStillTheMap() {
    var event = published();
    upload(event, admin(event));

    var response = readMap(event, participant(event));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("version", 1)
        .containsEntry("pointsOfInterest", List.of());
  }

  @Test
  @DisplayName("US-21 AC-1 a point that was removed is not on the map")
  void aRemovedPointIsNotOnTheMap() {
    var event = published();
    upload(event, admin(event));
    insertPoint(event, 1, "Wc", "WC norte", 0.5, 0.5);
    insertPoint(event, 1, "Wc", "WC desmontado", 0.6, 0.6, true);

    var response = readMap(event, participant(event));

    // A soft delete must not leave a WC on the participant's map (US-20 D4)
    assertThat(points(response)).singleElement()
        .satisfies(point -> assertThat(point).containsEntry("name", "WC norte"));
  }

  @Test
  @DisplayName("US-21 AC-2 after the team uploads a new version, opening the map again shows the new one")
  void aNewUploadIsWhatThePartcipantSeesNext() {
    var event = published();
    var sofia = admin(event);
    upload(event, sofia);
    var rita = participant(event);
    var onVersionOne = insertPoint(event, 1, "Stage", "Palco principal", 0.4, 0.4);
    assertThat(ApiClient.json(readMap(event, rita))).containsEntry("version", 1);

    var second = upload(event, sofia);

    assertThat(second).isEqualTo(2);
    var response = readMap(event, rita);
    assertThat(ApiClient.json(response)).containsEntry("version", 2);
    // The new version starts with a copy of the live points, and a copy is a point of its own (US-19 D8)
    assertThat(points(response)).singleElement().satisfies(point -> {
      assertThat(point).containsEntry("name", "Palco principal").containsEntry("type", "Stage")
          .containsEntry("position", Map.of("x", 0.4, "y", 0.4));
      assertThat(point.get("poiId")).isNotEqualTo(onVersionOne.toString());
    });
    // Both images are there: the older version stays readable for the requests that name it (US-27)
    assertThat(readImage(event, 1, rita).statusCode()).isEqualTo(200);
    assertThat(readImage(event, 2, rita).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-21 AC-1 an event with no map version at all is the same 404 on the metadata and the image")
  void anEventWithNoMapIsNotFound() {
    var event = published();
    var rita = participant(event);

    ApiClient.assertProblem(readMap(event, rita), 404);
    ApiClient.assertProblem(readImage(event, 1, rita), 404);
    assertThat(ApiClient.json(readMap(event, rita)).get("detail")).isEqualTo("Event not found.");
  }

  @Test
  @DisplayName("US-21 AC-1 the image is a PNG that is never sniffed and never cached")
  void theImageIsAPngThatIsNeverSniffedOrCached() {
    var event = published();
    upload(event, admin(event));

    var member = participant(event);
    var response = readImage(event, 1, member);
    var preview = api().get(imagePath(event, 1) + "?preview=true", JWKS.valid(member.toString()));
    assertThat(preview.statusCode()).isEqualTo(200);
    assertThat(preview.headers().firstValue("Cache-Control")).contains("no-store");
    assertThat(preview.body()).hasSizeLessThan(response.body().length());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
    // The bytes are a member's upload, re-encoded to PNG: they must never be interpreted as anything else (T9)
    assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
  }

  @Test
  @DisplayName("US-21 AC-2 the metadata is never cached, so an upload is never hidden behind a cache")
  void theMetadataIsNeverCached() {
    var event = published();
    upload(event, admin(event));

    var response = readMap(event, participant(event));

    // AC-2 is a caching question before it is anything else: the path of `current` does not change on an upload
    assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
  }

  @Test
  @DisplayName("US-21 AC-1 a version that does not exist, and another event's version number, have no image")
  void anUnknownOrOtherEventsVersionHasNoImage() {
    var event = published();
    var rita = participant(event);
    upload(event, admin(event));
    var other = published();
    var otherAdmin = admin(other);
    upload(other, otherAdmin);
    upload(other, otherAdmin);

    ApiClient.assertProblem(readImage(event, 2, rita), 404);
    ApiClient.assertProblem(readImage(event, 99, rita), 404);
    // Version 2 is a real version — of the other event; the lookup takes the event and the version
    assertThat(readImage(other, 2, otherAdmin).statusCode()).isEqualTo(200);
    assertThat(readImage(event, 1, rita).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-21 AC-1 a version whose file is gone from the volume is a 404, and the metadata still reads")
  void aMissingFileIsNotFoundAndTheMetadataStillReads() throws IOException {
    var event = published();
    upload(event, admin(event));
    var rita = participant(event);
    Files.delete(MAP_DIRECTORY.resolve(VenueMapVersion.imageFileOf(event, 1)));

    // The row and the file can only disagree if the volume was reset (US-19 D9): a 404, not a 500
    ApiClient.assertProblem(readImage(event, 1, rita), 404);
    assertThat(ApiClient.json(readMap(event, rita))).containsEntry("version", 1);
  }

  @ParameterizedTest(name = "[{index}] a participant of a {0} event")
  @CsvSource({"Published, true", "Closed, true", "Draft, false", "Suspended, false"})
  @DisplayName("US-21 AC-1 a participant reads the map of the statuses they may see, and gets 404 for the others")
  void aParticipantReadsWhatTheyMaySee(EventStatus status, boolean visible) {
    var event = mapped(status).eventId();
    var rita = participant(event);

    if (visible) {
      // A closed event's map stays readable: its help requests and reports still point at it (spec D3)
      assertThat(readMap(event, rita).statusCode()).isEqualTo(200);
      assertThat(readImage(event, 1, rita).statusCode()).isEqualTo(200);
    } else {
      ApiClient.assertProblem(readMap(event, rita), 404);
      ApiClient.assertProblem(readImage(event, 1, rita), 404);
    }
  }

  @ParameterizedTest(name = "[{index}] an EventAdmin of a {0} event")
  @EnumSource(EventStatus.class)
  @DisplayName("US-21 AC-1 an EventAdmin reads the map of their event in every status")
  void anEventAdminReadsItInEveryStatus(EventStatus status) {
    var mapped = mapped(status);

    assertThat(readMap(mapped.eventId(), mapped.admin()).statusCode()).isEqualTo(200);
    assertThat(readImage(mapped.eventId(), 1, mapped.admin()).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-21 AC-1 a non-member, another event's admin, a removed member, a FarolAdmin and an unknown "
      + "event are all the same 404")
  void everyRefusalIsTheSame404() {
    var event = published();
    upload(event, admin(event));
    var rita = participant(event);
    var otherEvent = published();
    var otherAdmin = admin(otherEvent);
    var removed = UUID.randomUUID();
    member(event, removed, Role.EventAdmin, Status.Removed, 1);
    var daniel = UUID.randomUUID();
    jdbc.sql("INSERT INTO global_role_copy (user_id, role, granted, version) VALUES (:u, 'FarolAdmin', true, 1)")
        .param("u", daniel).update();

    for (var user : List.of(UUID.randomUUID(), otherAdmin, removed, daniel)) {
      ApiClient.assertProblem(readMap(event, user), 404);
      ApiClient.assertProblem(readImage(event, 1, user), 404);
      ApiClient.assertProblem(api().get(imagePath(event, 1) + "?preview=true", JWKS.valid(user.toString())), 404);
    }
    ApiClient.assertProblem(readMap(UUID.randomUUID(), rita), 404);
    // The role gives no access to an event's data (features.md 4.1, confirmed 15 November 2026; US-14)
    assertThat(readMap(event, rita).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-21 AC-1 a refused read is recorded with its correlation id, and no point name or file name "
      + "reaches the log")
  void aRefusedReadIsRecordedWithoutTheNames(CapturedOutput output) {
    var event = published();
    upload(event, admin(event));
    var secret = "Bar do Ze " + UUID.randomUUID();
    insertPoint(event, 1, "Other", secret, 0.5, 0.5);
    var rita = participant(event);
    var stranger = UUID.randomUUID();
    var correlationId = UUID.randomUUID().toString();

    var refused = api().send("GET", currentPath(event), "Bearer " + JWKS.valid(stranger.toString()), null,
        "X-Correlation-Id", correlationId);
    assertThat(readMap(event, rita).statusCode()).isEqualTo(200);

    assertThat(refused.statusCode()).isEqualTo(404);
    assertThat(logLines(output)).anySatisfy(line -> {
      assertThat(line.get("message")).isEqualTo("Refused access to an event (US-14)");
      assertThat(line).containsEntry("userId", stranger.toString()).containsEntry("eventId", event.toString())
          .containsEntry("refusal", "NOT_A_MEMBER").containsEntry("correlationId", correlationId);
    });
    // The name is a member's free text and the file name is the volume's layout: neither belongs in a log (M-10)
    assertThat(output.getAll()).doesNotContain(secret)
        .doesNotContain(VenueMapVersion.imageFileOf(event, 1));
  }

  private UUID insertPoint(UUID eventId, int mapVersion, String type, String name, double x, double y) {
    return insertPoint(eventId, mapVersion, type, name, x, y, false);
  }
}
