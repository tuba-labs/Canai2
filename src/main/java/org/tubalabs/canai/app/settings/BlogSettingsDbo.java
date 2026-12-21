package org.tubalabs.canai.app.settings;

import java.util.Optional;
import lombok.Builder;

/** Registrations predating integrated publishing omit integrated and stay standalone. */
@Builder(toBuilder = true)
public record BlogSettingsDbo(String repository, boolean publish, boolean details,
                              boolean integrated, Optional<String> publicUrl) {
}
