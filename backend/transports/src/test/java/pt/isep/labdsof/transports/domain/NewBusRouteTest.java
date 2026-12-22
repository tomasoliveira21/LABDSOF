package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NewBusRouteTest {

  @Test
  @DisplayName("US-41 D2 the route and the name are trimmed")
  void trimmed() {
    assertThat(NewBusRoute.of(" 500 ", " Hospital S. João ", List.of(), false))
        .isEqualTo(new NewBusRoute("500", "Hospital S. João", List.of()));
    assertThat(NewBusRoute.of("500", null, null, false)).isEqualTo(new NewBusRoute("500", null, List.of()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   ", "\t"})
  @DisplayName("US-41 D2 a blank route is refused")
  void blankRoute(String route) {
    assertThatThrownBy(() -> NewBusRoute.of(route, null, List.of(), false))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("The route is blank.");
  }

  @Test
  @DisplayName("US-41 D2 a missing route is refused as blank")
  void missingRoute() {
    assertThatThrownBy(() -> NewBusRoute.of(null, null, List.of(), false))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("The route is blank.");
  }

  @Test
  @DisplayName("US-41 D2 a blank name is refused")
  void blankName() {
    assertThatThrownBy(() -> NewBusRoute.of("500", "  ", List.of(), false))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("The name is blank.");
  }

  @ParameterizedTest
  @ValueSource(strings = {"50\u00000", "5\t0", "500\u007f"})
  @DisplayName("US-41 D2 a route with a control character is refused, not stored (PostgreSQL refuses NUL)")
  void controlCharacterInRoute(String route) {
    assertThatThrownBy(() -> NewBusRoute.of(route, null, List.of(), false))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("The route has a control character.");
  }

  @Test
  @DisplayName("US-41 D2 a name with a control character is refused")
  void controlCharacterInName() {
    assertThatThrownBy(() -> NewBusRoute.of("500", "Hospital\u0000", List.of(), false))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("The name has a control character.");
  }

  @Test
  @DisplayName("US-37 D9 a bus route now carries its stops, and a repeated one is refused")
  void stops() {
    var stop = UUID.randomUUID();

    assertThat(NewBusRoute.of("500", null, List.of(stop), false).stopPoiIds()).containsExactly(stop);
    assertThatThrownBy(() -> NewBusRoute.of("500", null, List.of(stop, stop), false))
        .isInstanceOf(InvalidTransportOptionException.class).hasMessage("A stop is repeated.");
  }

  @Test
  @DisplayName("US-41 D2 departures are for shuttles")
  void departuresRefused() {
    assertThatThrownBy(() -> NewBusRoute.of("500", null, List.of(), true))
        .isInstanceOf(InvalidBusRouteException.class).hasMessage("Departures are for shuttles (US-37).");
  }

  @Test
  @DisplayName("US-41 D4 an event holds at most 20 routes")
  void limit() {
    assertThat(NewBusRoute.MAX_PER_EVENT).isEqualTo(20);
  }
}
