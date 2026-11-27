package org.tubalabs.canai.integration.ai;

import java.math.BigDecimal;

public record TokenCost(BigDecimal costPerInputToken,
                        BigDecimal costPerCachedToken,
                        BigDecimal costPerOutputToken) {
}
