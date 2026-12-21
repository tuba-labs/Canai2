package org.tubalabs.canai.integration.notification.matrix.session;

import lombok.Builder;

/** A receipt only. No message content, credentials or independent scheduling. */
@Builder(toBuilder = true)
record MatrixTransactionDbo(String scope, String type, String event) {
}
