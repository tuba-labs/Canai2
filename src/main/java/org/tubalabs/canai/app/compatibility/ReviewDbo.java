package org.tubalabs.canai.app.compatibility;

/** Only complete discovery findings. Reconstruct cited files and products from current inputs. */
record ReviewDbo(int version, String criteria, String fingerprint, Assessment assessment) {
}
