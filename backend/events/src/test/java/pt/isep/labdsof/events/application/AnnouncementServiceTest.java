package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.events.domain.Announcement;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

class AnnouncementServiceTest {
  private static final Instant NOW = Instant.parse("2027-05-01T22:00:00Z");
  private final UUID event = UUID.randomUUID();
  private final UUID user = UUID.randomUUID();
  private final InMemoryPorts ports = new InMemoryPorts();
  private final EventReader reader = new EventReader(ports, ports, ports, ports, Clock.systemUTC());
  private final Store store = new Store();
  private final AnnouncementService service = new AnnouncementService(reader, store);

  private void join(Role role, boolean published) {
    var dates = new DateRange(LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 8));
    var draft = Event.created(event, "Festival", "FAP", dates, "");
    ports.events.put(event, published ? draft.published("CODE") : draft);
    ports.upsertIfNewer(new Membership(event, user, role, Status.Active, Set.of(), 1));
  }

  @Test
  void adminPublishesUsingTheFeedClockAndTheStoreReceivesTheCursor() {
    join(Role.EventAdmin, true);
    var posted = service.publish(user, event, "Entry 1", NOW.plusSeconds(60));
    assertThat(posted.publishedAt()).isEqualTo(NOW);
    assertThat(posted.expiresAt()).isEqualTo(NOW.plusSeconds(60));
    assertThat(service.list(user, event, 0L))
        .isEqualTo(new AnnouncementService.Feed(NOW.plusSeconds(1), 1, true, List.of(new Announcements.Change(posted.announcementId(), posted))));
  }

  @Test
  void participantCannotPublish() {
    join(Role.RegularUser, true);
    assertThatThrownBy(() -> service.publish(user, event, "Entry 1", null)).isInstanceOf(ForbiddenException.class);
    assertThat(service.list(user, event, 0L).canPublish()).isFalse();
    assertThat(store.saved).isNull();
  }

  @Test
  void aDraftDoesNotAcceptPublicationEvenByItsAdmin() {
    join(Role.EventAdmin, false);
    assertThatThrownBy(() -> service.publish(user, event, "Entry 1", null)).isInstanceOf(EventNotOpenException.class);
    assertThat(service.list(user, event, 0L).canPublish()).isFalse();
    assertThat(store.saved).isNull();
  }

  @Test
  void changesUseTheServerClockAndCannotRestoreARemovedNotice() {
    join(Role.EventAdmin, true);
    var id = service.publish(user, event, "Entry 1", null).announcementId();
    var result = service.edit(user, event, id, 1, "Entry 2", NOW.plusSeconds(15), false);
    assertThat(result).isEqualTo(new Announcement(id, "Entry 2", NOW, NOW.plusSeconds(15), NOW, 2));
    assertThatThrownBy(() -> service.edit(user, event, id, 1, "Late", null, false))
        .isInstanceOf(AnnouncementChangedConcurrentlyException.class);
    assertThatThrownBy(() -> service.remove(user, event, id, 1))
        .isInstanceOf(AnnouncementChangedConcurrentlyException.class);
    assertThat(store.saved).isEqualTo(result);
    assertThat(service.remove(user, event, id, 2)).isEqualTo(NOW);
    assertThat(store.saved).isNull();
    assertThatThrownBy(() -> service.remove(user, event, id, 2)).isInstanceOf(AnnouncementNotFoundException.class);
    assertThatThrownBy(() -> service.edit(user, event, id, 1, "Entry 3", null, false))
        .isInstanceOf(AnnouncementNotFoundException.class);
  }

  private class Store implements Announcements {
    private Announcement saved;

    @Override public Boundary readBoundary(UUID id) {
      assertThat(id).isEqualTo(event);
      return new Boundary(NOW.plusSeconds(1), 1);
    }

    @Override public Instant lockForChange(UUID id) {
      assertThat(id).isEqualTo(event);
      return NOW;
    }

    @Override public void insert(UUID id, Announcement item) {
      assertThat(id).isEqualTo(event);
      saved = item;
    }

    @Override public Optional<Announcement> findActive(UUID eventId, UUID id, Instant now) {
      return Optional.ofNullable(saved).filter(item -> item.announcementId().equals(id));
    }

    @Override public void update(UUID eventId, Announcement notice) {
      saved = notice;
    }

    @Override public void remove(UUID eventId, UUID id, Instant now) {
      saved = null;
    }

    @Override public List<Change> changes(UUID id, Long since, Boundary before) {
      assertThat(id).isEqualTo(event);
      assertThat(since).isEqualTo(0L);
      assertThat(before).isEqualTo(new Boundary(NOW.plusSeconds(1), 1));
      return saved == null ? List.of() : List.of(new Change(saved.announcementId(), saved));
    }
  }
}
