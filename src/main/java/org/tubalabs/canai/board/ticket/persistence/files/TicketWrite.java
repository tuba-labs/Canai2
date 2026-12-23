package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.PortableFilename;

/**
 * Stages one entity's changes. The manifest and both file generations survive a failed commit.
 */
public final class TicketWrite implements AutoCloseable {
  private final TicketFiles files;
  private final TicketId ticket;
  private final Path work;
  private final Path entity;
  private final Path staged;
  private final Path previous;
  private final Clock clock;
  private Path activity;
  private final List<String> removals = new ArrayList<>();
  private final List<Path> childRemovals = new ArrayList<>();
  private final List<Runnable> checks = new ArrayList<>();
  private final List<Runnable> committed = new ArrayList<>();
  private boolean committing;
  private final TicketPublications publications;
  private final BiConsumer<TicketId, Optional<Path>> listener;
  private Optional<Path> publication;

  TicketWrite(TicketFiles files, TicketId ticket, Path work, Path entity, Clock clock,
      BiConsumer<TicketId, Optional<Path>> listener, TicketPublications publications)
      throws IOException {
    this.publications = publications;
    this.listener = listener;
    this.files = files;
    this.clock = clock;
    this.ticket = ticket;
    this.work = work;
    this.entity = entity;
    staged = Files.createDirectory(work.resolve("new"));
    previous = work.resolve("old");
  }

  public void text(String name, String content) throws IOException {
    content().text(name, content);
  }

  public void yaml(String name, Object value) throws IOException {
    content().yaml(name, value);
  }

  public Staged content() {
    return new Staged(staged);
  }

  public Staged at(Path directory) throws IOException {
    if (!directory.startsWith(entity) || !directory.equals(directory.normalize())) {
      throw new IllegalArgumentException("Cannot stage files outside the written entity.");
    }
    final Path path = staged.resolve(entity.relativize(directory));
    files.createDirectories(path);
    return new Staged(path);
  }

  /** Stages a child for publication with a new ticket directory. */
  public Staged child(String collection, UUID id) throws IOException {
    final Path child = part(staged, collection).resolve(id.toString());
    files.createDirectories(child);
    return new Staged(child);
  }

  public boolean gitBacked() {
    return !entity.startsWith(files.privateTickets());
  }

  public long upload(String storedName, InputStream content) throws IOException {
    return content().upload(storedName, content);
  }

  public void remove(String name) {
    content().remove(name);
  }

  public void removeChild(String collection, UUID id) {
    final Path child = part(entity, collection).resolve(id.toString());
    childRemovals.add(entity.relativize(child));
  }

  private static Path part(Path directory, String name) {
    if (!PortableFilename.valid(name) && !name.equals(".gitattributes")) {
      throw new IllegalArgumentException("Invalid ticket file component.");
    }
    return directory.resolve(name);
  }

  public void create() throws IOException {
    files.createDirectories(entity.getParent());
    if (files.directory(entity)) {
      throw new FileAlreadyExistsException(entity.toString());
    }
    publish("create", entity, List.of(), () -> {
      TicketFiles.move(staged, entity);
      return Optional.of(files.requireTicketPath(ticket, entity));
    });
  }

  public void update() throws IOException {
    update(entity);
  }

  public void update(Path destination) throws IOException {
    update(destination, Optional.empty());
  }

  /** Publish the receipt only after the private ticket has moved to the local archive. */
  public void accept(List<TicketId> parents) throws IOException {
    if (!entity.equals(files.privateTickets().resolve(ticket.value()))) {
      throw new IOException("Expected a private ticket for acceptance.");
    }
    final Path receipt = files.acceptance(ticket);
    files.createDirectories(receipt.getParent());
    final Path links = Files.createDirectory(work.resolve("receipt"));
    for (final TicketId parent : parents) {
      Files.createFile(links.resolve(parent.value()));
    }
    update(files.yoloArchive(ticket), Optional.of(receipt));
  }

  private void update(Path destination, Optional<Path> receipt) throws IOException {
    files.requireDirectory(entity);
    if (!destination.equals(entity)) {
      files.requireTicketPath(ticket, destination);
      files.createDirectories(destination.getParent());
      if (files.directory(destination)) {
        throw new FileAlreadyExistsException(destination.toString());
      }
    }
    final List<String> changed = prepareFiles();
    for (final Path child : childRemovals) {
      files.requireDirectory(entity.resolve(child));
      files.createDirectories(previous.resolve(child.getParent()));
      removals.add(child.toString().replace('\\', '/'));
    }
    if (changed.isEmpty() && removals.isEmpty() && destination.equals(entity)) {
      return;
    }
    publish(receipt.isPresent() ? "accept" : "update", destination, changed,
        () -> replaceFiles(destination, receipt, changed));
  }

  private Optional<Path> replaceFiles(Path destination, Optional<Path> receipt,
      List<String> changed) throws IOException {
    for (final String name : removals) {
      TicketFiles.move(entity.resolve(name), previous.resolve(name));
    }
    for (final String name : changed) {
      files.createDirectories(entity.resolve(name).getParent());
      replace(staged.resolve(name), entity.resolve(name));
    }
    if (!destination.equals(entity)) {
      TicketFiles.move(entity, destination);
    }
    if (receipt.isPresent()) {
      TicketFiles.move(work.resolve("receipt"), receipt.orElseThrow());
      return Optional.empty();
    }
    return Optional.of(files.requireTicketPath(ticket, destination));
  }

  private List<String> prepareFiles() throws IOException {
    Files.createDirectory(previous);
    final List<String> changed = new ArrayList<>();
    prepareFiles(staged, changed);
    for (final String name : removals) {
      files.requireFile(entity.resolve(name));
      files.createDirectories(previous.resolve(name).getParent());
    }
    return changed;
  }

  private void prepareFiles(Path directory, List<String> changed) throws IOException {
    for (final Path candidate : files.entries(directory)) {
      if (Files.isDirectory(candidate, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        prepareFiles(candidate, changed);
        continue;
      }
      files.requireFile(candidate);
      final String name = staged.relativize(candidate).toString().replace('\\', '/');
      final Path current = entity.resolve(name);
      if (!files.regular(current)) {
        changed.add(name);
      } else if (Files.mismatch(candidate, current) != -1) {
        files.createDirectories(previous.resolve(name).getParent());
        Files.copy(current, previous.resolve(name));
        changed.add(name);
      }
    }
  }

  void delete() throws IOException {
    files.requireDirectory(entity);
    publish("delete", entity, List.of(), () -> {
      TicketFiles.move(entity, previous);
      final Path source = files.requireTicketPath(ticket, entity);
      return source.equals(entity) ? Optional.empty() : Optional.of(source);
    });
  }

  private static void replace(Path source, Path current) throws IOException {
    try {
      Files.move(source, current, StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } catch (final AtomicMoveNotSupportedException e) {
      Files.move(source, current, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private void publish(String operation, Path destination, List<String> writes,
      IoSupplier<Optional<Path>> apply) throws IOException {
    final Path source = files.requireTicketPath(ticket, entity);
    if (!(operation.equals("delete") && source.equals(entity))
        && TicketActivityFile.stage(files, work, source, OffsetDateTime.now(clock))) {
      activity = files.requireTicketPath(ticket, destination).resolve(TicketActivityFile.NAME);
    }
    final Plan plan = new Plan(operation, relative(entity), relative(destination), writes,
        removals, activity == null ? null : relative(activity),
        operation.equals("accept") ? relative(files.acceptance(ticket)) : null);
    final byte[] manifest = TicketYaml.bytes(plan);
    // Keep staging, callbacks and cache loading outside the publication lock.
    publications.publish(ticket, () -> {
      checks.forEach(Runnable::run);
      Files.write(work.resolve("plan.yml"), manifest, CREATE_NEW);
      committing = true;
      final Optional<Path> result = apply.get();
      if (activity != null) {
        replace(work.resolve(TicketActivityFile.STAGED), activity);
      }
      Files.createFile(work.resolve("committed"));
      committing = false;
      publication = result;
      return null;
    });
  }

  private String relative(Path path) {
    if (path.startsWith(files.logs())) {
      return "logs/" + files.logs().relativize(path).toString().replace('\\', '/');
    }
    final Path root = path.startsWith(files.local()) ? files.local() : files.root();
    return root.relativize(path).toString().replace('\\', '/');
  }

  /** Only lock-free checks may run under the publication lock. */
  public void beforePublish(Runnable check) {
    checks.add(check);
  }

  public void afterCommit(Runnable action) {
    committed.add(action);
  }

  @Override
  public void close() throws IOException {
    if (committing) {
      return;
    }
    publications.publish(ticket, () -> {
      TicketTransactions.discard(files, work);
      return null;
    });
    if (publication != null) {
      listener.accept(ticket, publication);
      committed.forEach(Runnable::run);
    }
  }

  private record Plan(String operation, String source, String destination, List<String> writes,
                      List<String> removals, String activityFile, String receipt) {
  }

  public final class Staged {
    private final Path directory;

    private Staged(Path directory) {
      this.directory = directory;
    }

    public void text(String name, String content) throws IOException {
      Files.writeString(part(directory, name), content, UTF_8, CREATE_NEW);
    }

    public void yaml(String name, Object value) throws IOException {
      Files.write(part(directory, name), TicketYaml.bytes(value), CREATE_NEW);
    }

    public void remove(String name) {
      removals.add(staged.relativize(part(directory, name)).toString().replace('\\', '/'));
    }

    public long upload(String name, InputStream content) throws IOException {
      final InputStream source = gitBacked() ? BoardFileSize.limit(content) : content;
      return Files.copy(source, part(directory, name));
    }
  }
}
