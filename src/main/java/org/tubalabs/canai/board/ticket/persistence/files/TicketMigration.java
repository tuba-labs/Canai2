package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Offline only. The original directory is also the resume point between the two renames. */
public final class TicketMigration {
  private final TicketFiles files;
  private final RepositoryFiles registration;
  private final Path backup;
  private final Set<TicketId> seen = new HashSet<>();

  public TicketMigration(Path board) throws IOException {
    final Path checkout = board.toAbsolutePath().normalize();
    files = new TicketFiles(checkout);
    registration = new RepositoryFiles(checkout.getParent());
    backup = checkout.resolveSibling("." + checkout.getFileName() + "-ticket-backup");
  }

  public static void main(String[] args) throws IOException {
    if (args.length != 2) {
      throw new IllegalArgumentException("Expected migrate, verify or rollback and board path");
    }
    new TicketMigration(Path.of(args[1])).run(args[0]);
  }

  public void run(String mode) throws IOException {
    if (!List.of("migrate", "verify", "rollback").contains(mode)) {
      throw new IllegalArgumentException("Unknown migration mode");
    }
    seen.clear();
    final TicketTransactions transactions = new TicketTransactions(files);
    for (final Path work : List.of(transactions.directory(), transactions.privateWork(),
        files.root().resolve(".ticket-leases"), files.local().resolve(".ticket-leases"))) {
      for (final Path entry : registration.entries(work)) {
        if (entry.endsWith(".tmp")) {
          // Atomic lease writes leave this directory behind even after the lease is released.
          for (final Path staged : registration.entries(entry)) {
            requireIgnoreFile(staged);
          }
        } else {
          requireIgnoreFile(entry);
        }
      }
    }
    final List<Swap> swaps = new ArrayList<>();
    final Path complete = backup.resolve("complete");
    final boolean finished = registration.regular(complete);
    for (final Path live : List.of(files.activeTickets(), files.archivedTickets(),
        files.privateTickets(), files.maintenanceArchive(), files.yoloArchiveRoot())) {
      final Path saved = backup.resolve("original").resolve(backup.getParent().relativize(live));
      if (mode.equals("rollback")) {
        if (registration.directory(saved)) {
          swaps.add(new Swap(live, saved, null));
        }
      } else if (!finished && mode.equals("migrate")
          && (!registration.directory(saved) || !registration.directory(live))) {
        final Path source = registration.directory(saved) ? saved : live;
        if (registration.directory(source)) {
          registration.createDirectories(backup);
          final Path stage = Files.createTempDirectory(backup, "conversion-");
          convert(source, stage);
          swaps.add(new Swap(live, saved, stage));
        }
      } else if (registration.directory(live)) {
        convert(live, null);
      } else if (registration.directory(saved)) {
        throw new IOException("Missing converted collection " + live);
      }
    }
    if (mode.equals("rollback")) {
      if (finished) {
        Files.delete(complete);
      }
      for (final Swap swap : swaps) {
        swap.restore(backup);
      }
    } else if (mode.equals("migrate") && !finished) {
      for (final Swap swap : swaps) {
        swap.install();
      }
      registration.createDirectories(backup);
      Files.createFile(complete);
    }
  }

  private void requireIgnoreFile(Path entry) throws IOException {
    if (!entry.endsWith(".gitignore")) {
      throw new IOException("Recover outstanding ticket work first: " + entry);
    }
    registration.requireFile(entry);
  }

  private void convert(Path source, Path stage) throws IOException {
    for (final Path path : registration.entries(source)) {
      registration.requireDirectory(path);
      if (source.endsWith("tickets_done")) {
        YearMonth.parse(path.getFileName().toString());
        convert(path, stage == null ? null : Files.createDirectory(
            stage.resolve(path.getFileName())));
        continue;
      }
      final TicketId id = TicketFiles.ticketId(path);
      if (!seen.add(id)) {
        throw new IOException("Duplicate ticket " + id);
      }
      if (stage == null) {
        try {
          final TicketFiles reader = new TicketFiles(source);
          final TicketProjection view = reader.events.load(path);
          new ImportValidation(reader.snapshot(path, false), view).verify(path);
          for (final String ref : view.state().binaries().values()) {
            registration.requireFile(path.resolve(ref));
          }
        } catch (final IOException | RuntimeException failure) {
          throw new IOException("Cannot verify ticket " + id + " at " + path, failure);
        }
      } else {
        if (registration.occupied(path.resolve(TicketEvent.NAME))) {
          throw new IOException("Already converted ticket without backup receipt " + id);
        }
        new LegacyTicket(path, Files.createDirectory(stage.resolve(id.value()))).convert();
      }
    }
  }

  private record Swap(Path live, Path saved, Path stage) {
    void install() throws IOException {
      if (Files.exists(live)) {
        Files.createDirectories(saved.getParent());
        TicketFiles.move(live, saved);
      }
      TicketFiles.move(stage, live);
    }

    void restore(Path backup) throws IOException {
      if (Files.exists(live)) {
        TicketFiles.move(live, Files.createTempDirectory(backup, "converted-").resolve("data"));
      }
      TicketFiles.move(saved, live);
    }
  }
}
