package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;

record LocalCleanup(Path source, Path runtime, Path target) {
  MaintenanceOperation inspect(boolean rework) throws IOException {
    if (!target.isAbsolute() || !target.equals(target.normalize()) || target.getParent() == null
        || target.startsWith(runtime) || target.startsWith(source)) {
      throw new IOException("Expected a local file outside protected directories.");
    }
    MaintenanceTarget.requireLocal(target.getParent());
    for (Path parent = target.getParent(); parent != null; parent = parent.getParent()) {
      if (!Files.notExists(parent.resolve(".git"), NOFOLLOW_LINKS)) {
        throw new IOException("Use an implementation ticket for Git work.");
      }
    }
    if (rework && Files.notExists(target, NOFOLLOW_LINKS)) {
      return new MaintenanceOperation(Scope.READ_ONLY, target, "");
    }
    final MaintenanceOperation cleanup = new MaintenanceOperation(
        Scope.LOCAL_FILESYSTEM, target, MaintenanceTarget.fingerprint(target));
    if (!Files.notExists(cleanup.staging(), NOFOLLOW_LINKS)) {
      throw new IOException("Inspect the interrupted cleanup first.");
    }
    return cleanup;
  }

  static String delete(MaintenanceOperation approved) throws IOException {
    final Path target = approved.target();
    final Path held = approved.staging();
    Files.move(target, held);
    try {
      if (!approved.fingerprint().equals(MaintenanceTarget.fingerprint(held))
          || Thread.currentThread().isInterrupted()) {
        throw new IOException("File changed during cleanup.");
      }
      Files.delete(held);
    } catch (final IOException failure) {
      if (Files.notExists(target, NOFOLLOW_LINKS)) {
        Files.move(held, target);
      }
      throw failure;
    }
    if (!Files.notExists(target, NOFOLLOW_LINKS)) {
      throw new IOException("Deletion unconfirmed.");
    }
    return "Deleted " + target + " and verified absence.\n" + approved.fingerprint();
  }
}
