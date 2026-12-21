package pt.isep.labdsof.badges.domain;

import java.time.Instant;

public record BadgeSettings(Instant earningSince, Visibility visibility) {
  public static final BadgeSettings DEFAULT = new BadgeSettings(null, Visibility.Private);

  public enum Visibility { Private, Hidden }

  public boolean earningEnabled() {
    return earningSince != null;
  }

  public boolean accepts(Instant decisionTime) {
    return earningEnabled() && !decisionTime.isBefore(earningSince);
  }
}
