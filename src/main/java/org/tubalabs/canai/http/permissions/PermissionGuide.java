package org.tubalabs.canai.http.permissions;

import java.util.List;

public record PermissionGuide(String harness, String summary, List<Permission> agent,
                              List<Permission> workflow, boolean leases) {
  static PermissionGuide unavailable(String reason) {
    return new PermissionGuide("", "Execution unavailable. " + reason, List.of(), List.of(), false);
  }
}
