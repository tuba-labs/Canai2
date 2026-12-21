package org.tubalabs.canai.http;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class TicketCost {
  private TicketCost() {
  }

  public static String total(BigDecimal amount) {
    return "$" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
  }
}
