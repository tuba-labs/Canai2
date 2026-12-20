package org.tubalabs.canai.integration.notification;

import java.util.Optional;

public interface BlogPreview {
  Optional<byte[]> png(BlogPost post);
}
