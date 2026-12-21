package org.tubalabs.canai.app.settings;

import lombok.Builder;

@Builder(toBuilder = true)
public record YoloSettingsDbo(String repository, boolean enabled, boolean planningRequired) {
}
