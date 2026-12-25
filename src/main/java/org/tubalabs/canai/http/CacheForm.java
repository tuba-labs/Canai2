package org.tubalabs.canai.http;

import java.util.Optional;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.CacheLifetimesDbo;

record CacheForm(String tickets, String knowledge, String lessons, String skills, String reviews,
                 String investigations, String problems, String backgroundStatus) {

  Optional<CacheLifetimesDbo> parse(BindingResult errors) {
    final CacheLifetimesDbo values = CacheLifetimesDbo.builder()
        .tickets(seconds("tickets", tickets, errors))
        .knowledge(seconds("knowledge", knowledge, errors))
        .lessons(seconds("lessons", lessons, errors))
        .skills(seconds("skills", skills, errors))
        .reviews(seconds("reviews", reviews, errors))
        .investigations(seconds("investigations", investigations, errors))
        .problems(seconds("problems", problems, errors))
        .backgroundStatus(seconds("backgroundStatus", backgroundStatus, errors))
        .build();
    return errors.hasErrors() ? Optional.empty() : Optional.of(values);
  }

  private static Integer seconds(String field, String value, BindingResult errors) {
    if (value == null || value.isEmpty()) {
      return null;
    }
    if (value.matches("[0-9]+")) {
      try {
        final int seconds = Integer.parseInt(value);
        if (seconds > 0) {
          return seconds;
        }
      } catch (final NumberFormatException overflow) {
        // Report the supported range alongside other field errors.
      }
    }
    errors.rejectValue(field, "invalidSeconds");
    return null;
  }
}
