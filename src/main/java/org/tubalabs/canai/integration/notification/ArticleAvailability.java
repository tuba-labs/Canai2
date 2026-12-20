package org.tubalabs.canai.integration.notification;

import java.net.URI;

/** True once the deployed page contains at least the announced revision. */
public interface ArticleAvailability {
  boolean available(URI url, int revision);
}
