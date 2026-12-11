package org.tubalabs.canai.app.board.registration;

import lombok.Builder;

/** A board registration with a checkout path relative to the Canai runtime directory. */
@Builder(toBuilder = true)
public record BoardBaseDbo(
    String id,
    String name,
    String gitPath,
    String sshKey,
    String localFolder,
    Long githubInstallationId) {

  public BoardBaseDbo(String id, String name, String gitPath, String sshKey) {
    this(id, name, gitPath, sshKey, null, null);
  }
}
