package org.tubalabs.canai.app.report.video;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Channel;

@Builder(toBuilder = true)
record YouTubeSettingsDbo(String repository, UUID authorization, Channel channel,
                          String refreshToken, boolean enabled, UploadOptions options,
                          Instant verified) {
  @Override
  public String toString() {
    return "YouTube channel settings";
  }
}
