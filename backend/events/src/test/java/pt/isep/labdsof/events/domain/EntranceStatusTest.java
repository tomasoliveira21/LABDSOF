package pt.isep.labdsof.events.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EntranceStatusTest {

  private static final EntranceStatus LONG =
      new EntranceStatus(EntranceState.LongQueue, Instant.parse("2027-05-02T22:15:30Z"), UUID.randomUUID());

  private static PointOfInterest point(PoiType type) {
    return PointOfInterest.placed(UUID.randomUUID(), UUID.randomUUID(), 1, type, "Porta 2", 0.25, 0.75);
  }

  @Test
  @DisplayName("US-59 D4 the status stays with the entrance when it is renamed, removed or copied to a new map")
  void staysWithTheEntrance() {
    var gate = point(PoiType.Entrance).withEntrance(LONG);

    assertThat(gate.version()).isEqualTo(1);
    assertThat(gate.changed("Porta Norte", null, null).entrance()).isEqualTo(LONG);
    assertThat(gate.asDeleted().entrance()).isEqualTo(LONG);
    assertThat(gate.copiedTo(2, UUID.randomUUID()).entrance()).isEqualTo(LONG);
    assertThat(point(PoiType.Entrance).entrance()).isNull();
  }

  @Test
  @DisplayName("US-59 D1 only an entrance has a status, and a status is whole")
  void onlyAnEntrance() {
    var stage = point(PoiType.Stage);
    assertThatThrownBy(() -> stage.withEntrance(LONG)).isInstanceOf(IllegalArgumentException.class);
    var at = LONG.updatedAt();
    var by = LONG.updatedBy();
    assertThatThrownBy(() -> new EntranceStatus(null, at, by)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new EntranceStatus(EntranceState.Closed, null, by)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new EntranceStatus(EntranceState.Closed, at, null)).isInstanceOf(NullPointerException.class);
  }
}
