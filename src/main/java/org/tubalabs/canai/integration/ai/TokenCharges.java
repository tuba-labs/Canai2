package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

/** Estimated USD. Keep all components unrounded until display. */
public record TokenCharges(BigDecimal uncachedInput, BigDecimal cachedInput, BigDecimal output) {
  public BigDecimal total() {
    return uncachedInput.add(cachedInput).add(output);
  }

  public TokenCharges plus(TokenCharges other) {
    return new TokenCharges(uncachedInput.add(other.uncachedInput),
        cachedInput.add(other.cachedInput), output.add(other.output));
  }
}
