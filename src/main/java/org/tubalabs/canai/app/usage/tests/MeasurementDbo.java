package org.tubalabs.canai.app.usage.tests;

import java.util.regex.Pattern;

record MeasurementDbo(TestRunId run, String name, long nanos) {
  private static final Pattern NAME = Pattern.compile(
      "[a-zA-Z_$][a-zA-Z0-9_$]*(?:[./][a-zA-Z_$][a-zA-Z0-9_$]*)*#[a-zA-Z_$][a-zA-Z0-9_$]*");

  MeasurementDbo {
    if (run == null || name == null || name.length() > 512 || !NAME.matcher(name).matches()
        || nanos < 0 || nanos > 86_400_000_000_000L) {
      throw new IllegalArgumentException("Invalid case timing.");
    }
  }
}
