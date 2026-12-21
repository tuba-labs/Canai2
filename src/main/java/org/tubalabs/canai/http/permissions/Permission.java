package org.tubalabs.canai.http.permissions;

record Permission(String label, String value, Enforcement enforcement, String description) {
  enum Enforcement {
    SANDBOX("Sandbox"),
    CANAI("Canai"),
    REVIEW("Automatic review"),
    INSTRUCTION("Instruction only");

    private final String label;

    Enforcement(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }
}
