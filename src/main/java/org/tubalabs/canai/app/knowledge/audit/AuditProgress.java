package org.tubalabs.canai.app.knowledge.audit;

public record AuditProgress(boolean running, int completed, int total, String error) {
  static final AuditProgress IDLE = new AuditProgress(false, 0, 0, "");
}
