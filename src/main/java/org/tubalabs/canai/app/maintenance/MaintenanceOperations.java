package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketDbo;

@Component
@RequiredArgsConstructor
public class MaintenanceOperations {
  private final CanaiRuntimeDirectory runtime;
  private final MavenInstaller maven;
  private final CodebaseInstaller codebase;
  private final BlenderInstaller blender;

  public MaintenanceOperation plan(Path source, TicketDbo ticket) throws IOException {
    final Maintenance request = ticket.maintenance().orElseThrow();
    return inspect(source, request, ticket.responseVersion() > 0);
  }

  public String verifyCodebaseInstallation() throws IOException {
    return codebase.verifyInstalled();
  }

  public MaintenanceOperation inspect(Path source, Maintenance request, boolean rework)
      throws IOException {
    final Scope scope = request.scope();
    return switch (scope) {
      case READ_ONLY -> new MaintenanceOperation(scope, source, "");
      case REPOSITORY -> {
        final Path relative = Path.of(request.resource());
        final Path target = source.resolve(relative);
        if (relative.isAbsolute() || !target.startsWith(source)) {
          throw new IOException("Expected a repository-relative file.");
        }
        yield new MaintenanceOperation(scope, target, MaintenanceTarget.fingerprint(target));
      }
      case LOCAL_FILESYSTEM -> new LocalCleanup(source, runtime.path(), Path.of(request.resource()))
          .inspect(rework);
      case CODEBASE_MEMORY -> codebase.plan(rework);
      case BLENDER -> blender.plan(rework);
      case HOST, ADMINISTRATOR -> {
        final boolean machine = scope == Scope.ADMINISTRATOR;
        if (rework && Files.isDirectory(maven.location(machine), NOFOLLOW_LINKS)) {
          final Path directory = maven.location(machine);
          MaintenanceTarget.requireLocal(directory);
          yield new MaintenanceOperation(Scope.READ_ONLY, directory, "");
        }
        yield new MaintenanceOperation(scope, maven.destination(machine), "");
      }
    };
  }

  public String execute(Path source, Maintenance request, MaintenanceOperation approved)
      throws IOException {
    final boolean recheck =
        approved.scope() == Scope.READ_ONLY && request.scope() != Scope.READ_ONLY;
    if (!approved.equals(inspect(source, request, recheck))
        || Thread.currentThread().isInterrupted()) {
      throw new IOException("Resource changed or execution interrupted.");
    }
    final Path target = approved.target();
    if (recheck) {
      if (request.scope() == Scope.BLENDER) {
        return "Read-only recheck of Blender launcher " + target + "\n" + approved.fingerprint();
      }
      return "Read-only recheck of " + target + (request.scope() == Scope.LOCAL_FILESYSTEM
          ? ". File still absent." : ". Installation directory present. Check installed files.");
    }
    return switch (approved.scope()) {
      case READ_ONLY -> "Read-only inspection of " + target + ". No modification requested.";
      case REPOSITORY -> "Verified " + target + "\n" + approved.fingerprint();
      case CODEBASE_MEMORY -> codebase.install(target);
      case BLENDER -> blender.install(approved);
      case LOCAL_FILESYSTEM -> LocalCleanup.delete(approved);
      case HOST, ADMINISTRATOR -> maven.install(target, approved.scope() == Scope.ADMINISTRATOR);
    };
  }
}
