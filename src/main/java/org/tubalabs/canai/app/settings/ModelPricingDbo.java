package org.tubalabs.canai.app.settings;

import java.math.BigDecimal;
import lombok.NonNull;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.ai.TokenCost;

/** USD per million tokens. An empty model denotes the harness's Tool default choice. */
public record ModelPricingDbo(@NonNull String harness, @NonNull String model,
                              @NonNull String input, @NonNull String cached,
                              @NonNull String output) {
  public ModelPricingDbo {
    validate("input", input);
    validate("cached", cached);
    validate("output", output);
  }

  private static void validate(String field, String rate) {
    if (rate.length() > 100 || !rate.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) {
      throw new InvalidSetting(field, "Enter three nonnegative decimal rates.");
    }
  }

  TokenCost cost() {
    return TokenCost.perMillion(new BigDecimal(input), new BigDecimal(cached),
        new BigDecimal(output));
  }
}
