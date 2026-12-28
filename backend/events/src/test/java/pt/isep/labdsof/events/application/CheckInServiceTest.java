package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;

class CheckInServiceTest {
  private final InMemoryPorts ports = new InMemoryPorts();
  private final UUID user = UUID.randomUUID();
  private final UUID event = UUID.randomUUID();
  private final UUID code = UUID.randomUUID();
  private final LocalDate day = LocalDate.of(2027, 5, 2);
  private final Event draft = Event.created(event, "Festival", "FAP", new DateRange(day, day), "");
  private final Event live = draft.published("join");
  private final Store store = new Store();

  private CheckInService service(Role role, Event state, String time) {
    var clock = Clock.fixed(Instant.parse(time), ZoneOffset.UTC);
    ports.events.put(event, state);
    ports.upsertIfNewer(new Membership(event, user, role, Membership.Status.Active, Set.of(), 1));
    return new CheckInService(new EventReader(ports, ports, ports, ports, clock), store, ports, clock);
  }

  @ParameterizedTest
  @ValueSource(strings = {"2027-05-01T23:00:00Z", "2027-05-02T22:59:59.999999Z"})
  void bothEndsOfASingleLisbonDayCount(String time) {
    var service = service(Role.RegularUser, live, time);
    assertThat(service.checkIn(user, event, code)).isEqualTo(CheckInService.Outcome.RECORDED);
    assertThat(service.checkIn(user, event, code)).isEqualTo(CheckInService.Outcome.REPEAT);
    assertThat(store.recorded).isEqualTo(Instant.parse(time));
    assertThat(ports.published).singleElement().satisfies(message -> {
      assertThat(message.eventId()).isEqualTo(event);
      assertThat(message.actorUserId()).isEqualTo(user.toString());
      assertThat(message.occurredAt()).isEqualTo(store.recorded);
      assertThat(message.payload()).isEqualTo(Map.of("userId", user.toString(), "checkedInAt", time));
    });
  }

  @ParameterizedTest
  @ValueSource(strings = {"2027-05-01T22:59:59.999999Z", "2027-05-02T23:00:00Z"})
  void outsideTheLocalDayDoesNotCount(String time) {
    var service = service(Role.RegularUser, live, time);
    assertThatThrownBy(() -> service.checkIn(user, event, code)).isInstanceOf(EventNotRunningException.class);
    assertThat(store.recorded).isNull();
    assertThat(ports.published).isEmpty();
  }

  @Test
  void aLateRepeatConfirmsTheOriginalWithoutAnotherMessage() {
    var first = service(Role.RegularUser, live, "2027-05-02T10:00:00Z");
    assertThat(first.checkIn(user, event, code)).isEqualTo(CheckInService.Outcome.RECORDED);
    var later = service(Role.RegularUser, live, "2027-05-03T10:00:00Z");
    assertThat(later.checkIn(user, event, code)).isEqualTo(CheckInService.Outcome.REPEAT_OUTSIDE_WINDOW);
    assertThatThrownBy(() -> later.checkIn(user, event, event)).isInstanceOf(ForbiddenException.class);
    assertThat(ports.published).hasSize(1);
  }

  @Test
  void onlyPublishedEventsHaveAVenueQr() {
    var service = service(Role.EventAdmin, draft, "2027-05-02T10:00:00Z");
    assertThatThrownBy(() -> service.venueCode(user, event)).isInstanceOf(EventNotOpenException.class);
    assertThatThrownBy(() -> service.checkIn(user, event, code)).isInstanceOf(EventNotRunningException.class);
    ports.events.put(event, live);
    assertThat(service.venueCode(user, event)).isEqualTo(code);
    assertThatThrownBy(() -> service.checkIn(user, event, event)).isInstanceOf(ForbiddenException.class);
    store.changed = true;
    assertThatThrownBy(() -> service.checkIn(user, event, code)).isInstanceOf(EventNotFoundException.class);
    assertThat(store.recorded).isNull();
    assertThat(ports.published).isEmpty();
  }

  private class Store implements CheckIns {
    Instant recorded;
    boolean changed;

    @Override public Optional<UUID> lockVenueCode(Event state, Membership member) {
      assertThat(state.eventId()).isEqualTo(event);
      assertThat(member.userId()).isEqualTo(user);
      return changed ? Optional.empty() : Optional.of(code);
    }

    @Override public boolean alreadyRecorded(UUID eventId, UUID userId) {
      assertThat(eventId).isEqualTo(event);
      assertThat(userId).isEqualTo(user);
      return recorded != null;
    }

    @Override public boolean recordOnce(UUID eventId, UUID userId, Instant at) {
      assertThat(eventId).isEqualTo(event);
      assertThat(userId).isEqualTo(user);
      if (recorded != null) return false;
      recorded = at;
      return true;
    }
  }
}
