package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;

/**
 * Indexes directory identities, including occupied IDs whose records cannot be read.
 */
final class TicketLocations {
  private final TicketFiles files;
  private final TicketProblems problems;
  private final Path active;
  private final List<Path> archives;
  private final Map<TicketId, List<Path>> locations = new ConcurrentHashMap<>();
  private final Set<TicketId> activeIndex = ConcurrentHashMap.newKeySet();
  private boolean complete;

  TicketLocations(TicketFiles files, TicketProblems problems) {
    this.files = files;
    this.problems = problems;
    active = files.activeTickets();
    archives = files.archives();
  }

  Path active(TicketId id) {
    return active.resolve(id.value());
  }

  Path archive(TicketId id, YearMonth month, boolean maintenance) {
    if (!month.toString().matches("[0-9]{4}-[0-9]{2}")) {
      throw new IllegalArgumentException("Invalid archive month.");
    }
    final Path root = maintenance ? files.maintenanceArchive() : files.archivedTickets();
    return root.resolve(month.toString()).resolve(id.value());
  }

  void refresh(TicketTransactions transactions) {
    locations.clear();
    activeIndex.clear();
    problems.clear();
    scanDirectories();
    inspectPending(transactions.directory());
    inspectPending(transactions.privateWork());
  }

  private void scanDirectories() {
    complete = true;
    scanTickets(active);
    scanTickets(files.privateTickets());
    archives.forEach(this::scanArchive);
  }

  /** The display index can lag a committed move. Enumerate live paths under stable files. */
  List<Path> categoryReviewPaths() throws IOException {
    final TicketLocations snapshot = new TicketLocations(files, problems);
    snapshot.scanDirectories();
    if (!snapshot.complete) {
      throw new IOException("Cannot review categories while ticket directories are unreadable.");
    }
    return snapshot.allIds().stream().map(id -> snapshot.find(id).orElseThrow()).toList();
  }

  private void scanArchive(Path archive) {
    for (final Path month : entries(archive)) {
      try {
        parseMonth(month);
        scanTickets(month);
      } catch (final DateTimeParseException | IllegalArgumentException e) {
        problems.invalid(month, "Invalid archive month directory", e);
      }
    }
  }

  private void inspectPending(Path work) {
    for (final Path pending : entries(work)) {
      if (!pending.getFileName().toString().equals(".gitignore")) {
        problems.invalid(pending, "Unfinished ticket write. Inspect the staged files.", null);
      }
    }
  }

  private List<Path> entries(Path parent) {
    final Optional<List<Path>> result = problems.inspect(parent, () -> files.entries(parent));
    if (result.isEmpty()) {
      complete = false;
    }
    return result.orElse(List.of());
  }

  private void scanTickets(Path parent) {
    for (final Path dir : entries(parent)) {
      final Optional<TicketId> id = problems.inspect(dir,
          () -> new TicketId(dir.getFileName().toString()));
      if (id.isPresent()) {
        final List<Path> paths = locations.computeIfAbsent(id.get(), key -> new ArrayList<>());
        paths.add(dir);
        if (parent.equals(active) || parent.equals(files.privateTickets())) {
          activeIndex.add(id.get());
        }
        if (paths.size() > 1) {
          problems.invalid(dir, "Duplicate ticket ID at " + paths, null);
        }
      }
    }
  }

  Optional<Path> find(TicketId id) {
    final List<Path> paths = locations.getOrDefault(id, List.of());
    if (paths.size() > 1) {
      throw problems.invalid(paths.getLast(), "Duplicate ticket ID at " + paths, null);
    }
    return paths.stream().findFirst();
  }

  boolean occupied(TicketId id) throws IOException {
    if (!complete) {
      throw new IOException("Cannot allocate an ID while ticket directories are unreadable.");
    }
    if (locations.containsKey(id) || files.occupied(active(id))
        || files.occupied(files.privateTickets().resolve(id.value()))
        || files.occupied(files.yoloArchive(id))
        || files.occupied(files.acceptance(id))) {
      return true;
    }
    // A Git checkout may have introduced a ticket since the last index refresh.
    for (final Path archive : archives) {
      for (final Path month : files.entries(archive)) {
        if (problems.inspect(month, () -> parseMonth(month)).isPresent()
            && files.occupied(month.resolve(id.value()))) {
          return true;
        }
      }
    }
    return false;
  }

  void published(TicketId id, Path directory) {
    locations.put(id, List.of(directory));
    if (directory.getParent().equals(active) || directory.startsWith(files.privateTickets())) {
      activeIndex.add(id);
    } else {
      activeIndex.remove(id);
    }
  }

  void deleted(TicketId id) {
    locations.remove(id);
    activeIndex.remove(id);
  }

  static YearMonth parseMonth(Path directory) {
    final String name = directory.getFileName().toString();
    if (!name.matches("[0-9]{4}-[0-9]{2}")) {
      throw new IllegalArgumentException("Expected yyyy-MM.");
    }
    return YearMonth.parse(name);
  }

  List<TicketId> activeIds() {
    return activeIndex.stream().sorted(Comparator.comparing(TicketId::value)).toList();
  }

  boolean hasArchive() {
    return !complete || locations.size() > activeIndex.size();
  }

  List<TicketId> allIds() {
    return locations.keySet().stream().sorted(Comparator.comparing(TicketId::value)).toList();
  }

  List<TicketId> archivedIds(YearMonth month) {
    final List<Path> parents = archives.stream()
        .map(root -> root.resolve(month.toString())).toList();
    return locations.entrySet().stream()
        .filter(entry -> entry.getValue().stream().anyMatch(p -> parents.contains(p.getParent())))
        .map(Map.Entry::getKey).sorted(Comparator.comparing(TicketId::value)).toList();
  }

  List<YearMonth> archiveMonths() {
    return locations.values().stream().flatMap(List::stream).map(Path::getParent)
        .filter(path -> archives.contains(path.getParent()))
        .map(path -> YearMonth.parse(path.getFileName().toString()))
        .distinct().sorted(Comparator.reverseOrder()).toList();
  }
}
