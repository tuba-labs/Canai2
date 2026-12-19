package org.tubalabs.canai.http;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class TicketCost {
  private TicketCost() {
  }

  public static String total(BigDecimal amount) {
    return amount.compareTo(new BigDecimal("0.01")) < 0 ? exact(amount)
        : "$" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
  }

  public static String exact(BigDecimal amount) {
    final BigDecimal value = amount.stripTrailingZeros();
    return "$" + value.setScale(Math.max(2, value.scale())).toPlainString();
  }
}
