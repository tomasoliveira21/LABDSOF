package pt.isep.labdsof.badges.domain;

import java.util.UUID;

public record BadgeProgress(Track track, UUID eventId, int qualifyingCount, Tier tier) {

  public enum Track { ReportHistory, EventReporter, EventAttendance }

  public enum Tier {
    Wood, Bronze, Silver, Gold, Platinum, Diamond;

    public static Tier forCount(int count) {
      if (count < 1) {
        throw new IllegalArgumentException("Only a positive count earns a badge");
      }
      if (count >= 500) return Diamond;
      if (count >= 100) return Platinum;
      if (count >= 50) return Gold;
      if (count >= 10) return Silver;
      if (count >= 3) return Bronze;
      return Wood;
    }
  }
}
