package org.tubalabs.canai.app.restart;

/** Discard stale caches before reopening admission. Managed instances reopen stores lazily. */
public record OwnershipAcquired(boolean standalone) {
}
