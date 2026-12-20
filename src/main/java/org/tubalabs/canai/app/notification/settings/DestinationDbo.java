package org.tubalabs.canai.app.notification.settings;

import java.util.UUID;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;

/** Private runtime settings. The route changes when the remote conversation changes. */
record DestinationDbo(String board, Destination destination, UUID route, UUID revision,
                      Access access, UUID problemSubscription) {
}
