package org.tubalabs.canai.app.deployment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.tubalabs.canai.board.hooks.DeploymentCron;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;

record DeploymentCadence(DeploymentSettingsDbo settings, ZoneId zone, Instant start) {
  Instant next(Instant now) {
    return switch (settings.mode()) {
      case INTERVAL -> {
        final Duration interval = Duration.ofMinutes(settings.intervalMinutes());
        final long elapsed = Duration.between(start, now).dividedBy(interval);
        yield start.plus(interval.multipliedBy(Math.max(0, elapsed) + 1));
      }
      case CRON -> DeploymentCron.parse(settings.cron()).next(now.atZone(zone)).toInstant();
      case DAILY -> nextDay(now, LocalTime.parse(settings.dailyTime()));
      case OFF -> throw new IllegalStateException("Disabled deployments have no schedule.");
    };
  }

  // Skip a missing local time and use only the first occurrence of a repeated minute.
  private Instant nextDay(Instant now, LocalTime time) {
    LocalDate date = now.atZone(zone).toLocalDate();
    while (true) {
      final LocalDateTime local = date.atTime(time);
      final Instant instant = local.atZone(zone).toInstant();
      if (instant.isAfter(now) && !zone.getRules().getValidOffsets(local).isEmpty()) {
        return instant;
      }
      date = date.plusDays(1);
    }
  }
}
