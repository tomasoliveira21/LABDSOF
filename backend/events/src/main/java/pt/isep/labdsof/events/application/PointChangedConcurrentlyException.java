package pt.isep.labdsof.events.application;

/**
 * Two members changed one point from the same read (US-20 D2): the loser gets a {@code 409} and writes nothing.
 *
 * <p>Without the guard both would commit and publish two {@code PointOfInterestChanged} carrying one version, and
 * Transports — which applies only a strictly newer version — would keep whichever arrived first. The same trap
 * US-06 hit on the first EventAdmin of an event, where a test found it.
 */
public class PointChangedConcurrentlyException extends RuntimeException {

  public PointChangedConcurrentlyException() {
    super("point changed concurrently");
  }
}
