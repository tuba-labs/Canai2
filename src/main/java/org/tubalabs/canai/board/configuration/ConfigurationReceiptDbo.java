package org.tubalabs.canai.board.configuration;

import java.util.Map;
import lombok.Builder;

/** Local recovery copy and publication disclosure. Neither is supplied by the checkout. */
@Builder(toBuilder = true)
public record ConfigurationReceiptDbo(Map<String, String> accepted, boolean edited,
                                      String disclosedTo) {
  public ConfigurationReceiptDbo {
    accepted = Map.copyOf(accepted);
  }

  public static ConfigurationReceiptDbo empty() {
    return new ConfigurationReceiptDbo(Map.of(), false, "");
  }
}
