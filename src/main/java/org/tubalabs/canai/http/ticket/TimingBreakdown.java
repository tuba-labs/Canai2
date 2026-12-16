package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.RunTiming;

record TimingBreakdown(String label, String elapsed, List<Share> shares, String inference) {
  static TimingBreakdown of(String label, RunTiming timing) {
    final long elapsed = timing.elapsedMs();
    final OptionalLong model = timing.modelMs();
    final List<Share> shares = List.of(
        model.isPresent() ? share("Model response", model.getAsLong(), elapsed)
            : new Share("Model response", "Unavailable", null),
        share("Test commands", timing.testMs(), elapsed),
        share("Other commands", timing.commandMs(), elapsed),
        share("Unattributed", timing.otherMs(), elapsed));
    final OptionalLong inference = timing.inferenceMs();
    return new TimingBreakdown(label, duration(elapsed), shares,
        inference.isPresent() ? duration(inference.getAsLong()) : null);
  }

  private static Share share(String label, long time, long elapsed) {
    final long percent = elapsed == 0 ? 0 : Math.round(time * 100.0 / elapsed);
    return new Share(label, duration(time), percent);
  }

  private static String duration(long time) {
    if (time == 0) {
      return "0s";
    }
    if (time < 1000) {
      return time + "ms";
    }
    if (time < 10000 && time % 1000 != 0) {
      return String.format(Locale.ROOT, "%.1fs", time / 1000.0);
    }
    final long seconds = Math.round(time / 1000.0);
    if (seconds >= 3600) {
      return seconds / 3600 + "h " + seconds / 60 % 60 + "m " + seconds % 60 + "s";
    }
    return seconds < 60 ? seconds + "s" : seconds / 60 + "m " + seconds % 60 + "s";
  }

  record Share(String label, String duration, Long percent) {
  }
}
