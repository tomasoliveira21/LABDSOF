package pt.isep.labdsof.badges.adapters.in.web;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.badges.adapters.in.web.generated.api.BadgesApi;
import pt.isep.labdsof.badges.adapters.in.web.generated.model.Badge;
import pt.isep.labdsof.badges.adapters.in.web.generated.model.BadgePreferences;
import pt.isep.labdsof.badges.adapters.in.web.generated.model.BadgeTier;
import pt.isep.labdsof.badges.adapters.in.web.generated.model.BadgeTrack;
import pt.isep.labdsof.badges.adapters.out.persistence.JdbcBadgeProgress;
import pt.isep.labdsof.badges.application.BadgePreferencesService;
import pt.isep.labdsof.badges.application.DeletedAccountException;
import pt.isep.labdsof.badges.domain.BadgeSettings;

@RestController
class BadgesController implements BadgesApi {

  private final JdbcBadgeProgress progress;
  private final BadgePreferencesService preferences;

  BadgesController(JdbcBadgeProgress progress, BadgePreferencesService preferences) {
    this.preferences = preferences;
    this.progress = progress;
  }

  @Override
  public ResponseEntity<List<Badge>> listMyBadges() {
    var badges = progress.findForAccount(currentUser()).stream()
        .map(badge -> new Badge(BadgeTrack.fromValue(badge.track().name()), badge.eventId(),
            badge.qualifyingCount(), BadgeTier.fromValue(badge.tier().name())))
        .toList();
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(badges);
  }

  @Override
  public ResponseEntity<BadgePreferences> getMyBadgePreferences() {
    return response(preferences.get(currentUser()));
  }

  @Override
  public ResponseEntity<BadgePreferences> putMyBadgePreferences(BadgePreferences request) {
    var visibility = BadgeSettings.Visibility.valueOf(request.visibility().getValue());
    return response(preferences.replace(currentUser(), request.earningEnabled(), visibility));
  }

  /** The answer of {@link AccountStatusFilter}, for a deletion that ended after the filter let the request in. */
  @ExceptionHandler(DeletedAccountException.class)
  ResponseEntity<ProblemDetail> deletedAccount(DeletedAccountException e) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"")
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage()));
  }

  private static ResponseEntity<BadgePreferences> response(BadgeSettings settings) {
    return ResponseEntity.ok(new BadgePreferences(settings.earningEnabled(),
        BadgePreferences.VisibilityEnum.fromValue(settings.visibility().name())));
  }

  private static UUID currentUser() {
    var authentication = (JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication();
    return UUID.fromString(authentication.getToken().getSubject());
  }
}
