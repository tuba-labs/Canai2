package org.tubalabs.canai.app.compatibility;

import java.util.Locale;

/** Only fixed diagnostics can reach Jobs and Problems. */
public final class ReviewFailure extends IllegalStateException {
  ReviewFailure(String message) {
    super(message);
  }

  ReviewFailure(String message, Throwable cause) {
    super(message, cause);
  }

  static ReviewFailure engine(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      final String message = String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
      if (message.contains("input") && (message.contains("limit") || message.contains("reject")
          || message.contains("too long") || message.contains("too large"))
          || message.contains("context length") || message.contains("1048576")) {
        return new ReviewFailure("Design engine rejected the input. Check the model's input "
            + "limit or select another design engine and retry.", failure);
      }
    }
    return new ReviewFailure("Design run failed. Check the engine, input limits and local "
        + "Canai MCP connection, then retry.", failure);
  }

  public static String explain(Throwable failure) {
    return failure instanceof ReviewFailure ? failure.getMessage()
        : "Check testing branch access and approved Knowledge, then retry.";
  }
}
