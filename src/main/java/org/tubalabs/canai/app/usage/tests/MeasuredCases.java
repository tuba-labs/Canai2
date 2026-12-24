package org.tubalabs.canai.app.usage.tests;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class MeasuredCases {
  // Surefire may append an invocation index or parameter display to the method.
  private static final Pattern METHOD = Pattern.compile(
      "([a-zA-Z_$][a-zA-Z0-9_$]*)(?:\\(.*\\))?(?:\\[.*\\])?");
  private static final Pattern SECONDS = Pattern.compile("[0-9]{1,5}(?:\\.[0-9]{1,9})?");
  private static final Pattern SUITE = Pattern.compile(
      "[a-zA-Z_$][a-zA-Z0-9_$]*(?:\\.[a-zA-Z_$][a-zA-Z0-9_$]*)*");
  private final TestRunId run;
  @Getter
  private final List<MeasurementDbo> values = new ArrayList<>();
  boolean partial;

  void add(String suite, String type, String method, String seconds) {
    if (!qualified(suite) || type != null && !qualified(type)
        || method == null || seconds == null || method.length() > 1024
        || !SECONDS.matcher(seconds).matches()) {
      partial = true;
      return;
    }
    final Matcher match = METHOD.matcher(method);
    if (!match.matches() || values.size() >= 100_000) {
      partial = true;
      return;
    }
    final String owner = type == null || suite.equals(type) ? suite : suite + "/" + type;
    try {
      final long nanos = new BigDecimal(seconds).movePointRight(9).longValueExact();
      values.add(new MeasurementDbo(run, owner + "#" + match.group(1), nanos));
    } catch (final IllegalArgumentException invalid) {
      partial = true;
    }
  }

  private static boolean qualified(String value) {
    return value != null && value.length() <= 512 && SUITE.matcher(value).matches();
  }

  void batch(List<?> cases) {
    for (final Object entry : cases) {
      if (entry instanceof Map<?, ?> item && item.size() == 4
          && item.get("suite") instanceof String suite && item.get("test") instanceof String test
          && item.get("seconds") instanceof Number seconds
          && ("passed".equals(item.get("outcome")) || "failed".equals(item.get("outcome")))) {
        add(suite, null, test, new BigDecimal(seconds.toString()).toPlainString());
      } else {
        partial = true;
      }
    }
  }
}
