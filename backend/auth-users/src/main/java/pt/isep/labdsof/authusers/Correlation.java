package pt.isep.labdsof.authusers;

import java.util.function.Supplier;
import org.slf4j.MDC;

/** The correlation id of the request being served, in the MDC: in every log line and in every outbox row. */
public final class Correlation {

  public static final String MDC_KEY = "correlationId";

  private Correlation() {}

  /** Runs {@code work} under {@code correlationId} and then puts back the one that was there, if any. */
  public static <T> T with(String correlationId, Supplier<T> work) {
    var previous = MDC.get(MDC_KEY);
    put(correlationId);
    try {
      return work.get();
    } finally {
      put(previous);
    }
  }

  private static void put(String correlationId) {
    if (correlationId == null) {
      MDC.remove(MDC_KEY);
    } else {
      MDC.put(MDC_KEY, correlationId);
    }
  }
}
