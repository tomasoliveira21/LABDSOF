package pt.isep.labdsof.badges;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * SDD rule R3: the fixtures match what Auth &amp; Users and Events publish, as contracts/events/consumed
 * describes them. Needs no Spring context; an *IT because it reads the contract files.
 */
class ConsumedContractIT {

  private static final UUID ID = UUID.randomUUID();
  private static final UUID USER = UUID.randomUUID();

  private static JsonSchema schema(String file) {
    return schema(Path.of("contracts", "events", "consumed", file));
  }

  private static JsonSchema schema(Path file) {
    var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
    var path = file.toAbsolutePath().normalize();
    return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
        .getSchema(SchemaLocation.of(path.toUri().toString()), config);
  }

  @Test
  void checkInMatchesBothSidesOfTheEventsContract() {
    var name = "check-in.recorded.schema.json";
    var body = ReportBroker.checkIn(ID, UUID.randomUUID(), USER, Instant.parse("2027-05-02T18:05:00Z"));
    var producer = schema(Path.of("..", "events", "contracts", "events", name));
    for (var contract : new JsonSchema[] {schema(name), producer}) {
      assertThat(contract.validate(body, InputFormat.JSON)).isEmpty();
      assertThat(contract.validate(body.replace("checkedInAt", "other"), InputFormat.JSON)).isNotEmpty();
      assertThat(contract.validate(body.replace(USER.toString(), "invalid"), InputFormat.JSON)).isNotEmpty();
    }
  }

  @Test
  @DisplayName("US-05 D9 the UserStatusChanged the tests publish matches the consumed schema, which refuses what the "
      + "listener dead-letters")
  void userStatusChanged() {
    var schema = schema("user-status.changed.schema.json");
    var valid = AccountMessages.status(ID, USER, "Disabled", 2);
    assertThat(schema.validate(valid, InputFormat.JSON)).isEmpty();
    assertThat(schema.validate(AccountMessages.status(ID, USER, "Active", 3), InputFormat.JSON)).isEmpty();
    for (var invalid : new String[] {AccountMessages.status(ID, USER, "Deleted", 2),
        AccountMessages.status(ID, USER, "Disabled", 0), valid.replace("\"auth-users\"", "\"reports\""),
        valid.replace(USER.toString(), "not-a-uuid")}) {
      assertThat(schema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }

  @Test
  @DisplayName("US-05 D9 the UserDeleted the tests publish matches the consumed schema, which refuses what the listener "
      + "dead-letters")
  void userDeleted() {
    var schema = schema("user.deleted.schema.json");
    var valid = AccountMessages.deleted(ID, USER, 4);
    assertThat(schema.validate(valid, InputFormat.JSON)).isEmpty();
    for (var invalid : new String[] {AccountMessages.deleted(ID, USER, 0),
        valid.replace("\"auth-users\"", "\"reports\""), valid.replace("\"deletedAt\":\"2027-05-08T23:14:05Z\",", ""),
        valid.replace("\"deletedAt\":\"2027-05-08T23:14:05Z\"", "\"deletedAt\":\"yesterday\"")}) {
      assertThat(schema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }
}
