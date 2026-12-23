package pt.isep.labdsof.events.domain;

import java.util.List;
import java.util.Objects;

/**
 * A place on a map version's image and its latitude and longitude (ADR-007 decision 6, #251). A version has none or
 * three: three pairs fix the affine transform the phone pages use to put the phone's position on the image, in the
 * browser (record of 18 December 2026, decision 1). The bounds are those of {@code map_reference_point}.
 */
public record ReferencePoint(MapPosition position, double latitude, double longitude) {

  /** Spec US-23 AC-2 D3: below this, the three points are almost on one line and the transform cannot be trusted. */
  static final double MIN_SHAPE = 0.05;

  /** Spec US-23 AC-2 D3: the longest side on the image, below which a small click error moves the whole map. */
  static final double MIN_SPREAD = 0.2;

  public ReferencePoint {
    Objects.requireNonNull(position, "position");
    if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) { // also refuses NaN
      throw new InvalidReferencePointsException("latitude must be between -90 and 90 and longitude between -180 and 180");
    }
  }

  /** A point a request carries: every bound is the caller's {@code 400} (D4). */
  public static ReferencePoint of(double x, double y, double latitude, double longitude) {
    if (!(x >= 0 && x <= 1) || !(y >= 0 && y <= 1)) {
      throw new InvalidReferencePointsException("x and y must be between 0 and 1");
    }
    return new ReferencePoint(new MapPosition(x, y), latitude, longitude);
  }

  /** The three points of a version, refused when there are not three or they cannot place a phone (D3). */
  public static List<ReferencePoint> checked(List<ReferencePoint> points) {
    if (points.size() != 3) {
      throw new InvalidReferencePointsException("a map version takes exactly three reference points");
    }
    var a = points.get(0);
    var b = points.get(1);
    var c = points.get(2);
    // Longitude scaled by the cosine of the latitude, so a degree is about the same distance both ways
    var scale = Math.cos(Math.toRadians((a.latitude + b.latitude + c.latitude) / 3));
    var image = shape(a.position.x(), a.position.y(), b.position.x(), b.position.y(), c.position.x(), c.position.y());
    var ground = shape(a.longitude * scale, a.latitude, b.longitude * scale, b.latitude, c.longitude * scale,
        c.latitude);
    if (Math.abs(image) < MIN_SHAPE || Math.abs(ground) < MIN_SHAPE) {
      throw new InvalidReferencePointsException("the three reference points must not lie almost on one line");
    }
    // y grows down on the image and latitude grows up, so the same turn has opposite signs; equal ones are a mirror
    if (image > 0 == ground > 0) {
      throw new InvalidReferencePointsException("the three reference points are mirrored: two of them are swapped");
    }
    if (longest(a.position.x(), a.position.y(), b.position.x(), b.position.y(), c.position.x(), c.position.y())
        < MIN_SPREAD * MIN_SPREAD) {
      throw new InvalidReferencePointsException("the three reference points are too close together on the map");
    }
    return List.copyOf(points);
  }

  /**
   * Twice the triangle's area over its longest side squared: 0 on a line, about 0.87 for an equilateral one; its sign
   * is the way the three points turn.
   */
  static double shape(double ax, double ay, double bx, double by, double cx, double cy) {
    var cross = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    var longest = longest(ax, ay, bx, by, cx, cy);
    return longest == 0 ? 0 : cross / longest;
  }

  /** The longest side, squared. */
  private static double longest(double ax, double ay, double bx, double by, double cx, double cy) {
    return Math.max(Math.max(square(bx - ax, by - ay), square(cx - ax, cy - ay)), square(cx - bx, cy - by));
  }

  private static double square(double dx, double dy) {
    return dx * dx + dy * dy;
  }
}
