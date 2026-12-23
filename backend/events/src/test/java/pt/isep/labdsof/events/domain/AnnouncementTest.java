package pt.isep.labdsof.events.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnnouncementTest {
  private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

  @Test
  void messageIsBoundedPlainText() {
    for (String invalid : new String[] {null, "", "  \t", "a\0b", "x".repeat(501)}) {
      assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), invalid, NOW, null))
          .isInstanceOf(InvalidAnnouncementException.class);
    }
    assertThat(new Announcement(UUID.randomUUID(), "x".repeat(500), NOW, null).message()).hasSize(500);
    assertThat(new Announcement(UUID.randomUUID(), "  <b>Gate 1</b> ", NOW, null).message()).isEqualTo("<b>Gate 1</b>");
  }

  @Test
  void expiryMustBeStrictlyAfterPublication() {
    assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), "Gate 1", NOW, NOW))
        .isInstanceOf(InvalidAnnouncementException.class);
    assertThat(new Announcement(UUID.randomUUID(), "Gate 1", NOW, NOW.plusSeconds(1)).expiresAt())
        .isEqualTo(NOW.plusSeconds(1));
  }

  @Test
  void editsKeepThePublicationAndOnlyChangeExpiryWhenRequested() {
    var end = NOW.plusSeconds(60);
    var posted = new Announcement(UUID.randomUUID(), "Gate 1", NOW, end);
    var at = NOW.plusSeconds(5);
    assertThat(posted.edit(" Gate 2 ", null, false, at))
        .isEqualTo(new Announcement(posted.announcementId(), "Gate 2", NOW, end, at, 2));
    assertThat(posted.edit("Gate 2", null, true, at).expiresAt()).isNull();
    assertThat(posted.edit("Gate 2", at.plusSeconds(5), false, at).expiresAt()).isEqualTo(at.plusSeconds(5));
    assertThatThrownBy(() -> posted.edit("Gate 2", at, false, at)).isInstanceOf(InvalidAnnouncementException.class);
    assertThatThrownBy(() -> posted.edit("Gate 2", end, true, at)).isInstanceOf(InvalidAnnouncementException.class);
  }
}
