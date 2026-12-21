package org.tubalabs.canai.app.restart;

/** Saves transient state after all admitted writes have completed. */
public interface RestartCheckpoint {
  void save();
}
