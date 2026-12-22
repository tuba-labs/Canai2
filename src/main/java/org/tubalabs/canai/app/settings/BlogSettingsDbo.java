package org.tubalabs.canai.app.settings;

import java.util.Optional;
import lombok.Builder;

/** Registrations predating integrated publishing omit integrated and stay standalone. */
@Builder(toBuilder = true)
public record BlogSettingsDbo(String repository, boolean publish, boolean details,
                              boolean integrated, Optional<String> publicUrl,
                              Optional<String> separateRepository, HomepageLink homepageLink,
                              Optional<String> otherUrl) {
  public BlogSettingsDbo {
    if (homepageLink == null) {
      homepageLink = HomepageLink.SOURCE;
    }
  }

  public BlogSettingsDbo(String repository, boolean publish, boolean details, boolean integrated,
      Optional<String> publicUrl) {
    this(repository, publish, details, integrated, publicUrl, Optional.empty(), HomepageLink.SOURCE,
        Optional.empty());
  }

  public String destination() {
    return separateRepository.orElse(repository);
  }
}
