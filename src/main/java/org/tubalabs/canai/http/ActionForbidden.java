package org.tubalabs.canai.http;

/** A valid session cannot perform this operation. Only use fixed, public explanations. */
public final class ActionForbidden extends RuntimeException {
  public ActionForbidden(String message) {
    super(message);
  }
}
