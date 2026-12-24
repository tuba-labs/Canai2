package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.PortableFilename;

/** Collect logical changes and publish them in one append under the ticket lock. */
public final class TicketWrite implements AutoCloseable {
  private final TicketFiles files;
  private final TicketId ticket;
  private final Path work;
  private final Path entity;
  private final Path staged;
  private final Path root;
  private final Map<String, String> writes = new LinkedHashMap<>();
  private final Map<String, String> binaries = new LinkedHashMap<>();
  private final Clock clock;
  private final List<String> removals = new ArrayList<>();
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
    root = files.requireTicketPath(ticket, entity);
  }

  public void text(String name, String content) throws IOException {
    content().text(name, content);
  }

  public void yaml(String name, Object value) throws IOException {
    content().yaml(name, value);
  }

  public Staged content() {
    return new Staged(entity);
  }

  public Staged at(Path directory) throws IOException {
    if (!directory.startsWith(entity) || !directory.equals(directory.normalize())) {
      throw new IllegalArgumentException("Cannot stage files outside the written entity.");
    }
    if (Files.exists(directory.getParent(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      files.events.disk.directory(directory);
    }
    return new Staged(directory);
  }

  /** Stages a child for publication with a new ticket directory. */
  public Staged child(String collection, UUID id) throws IOException {
    final Path child = part(entity, collection).resolve(id.toString());
    return at(child);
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
    removals.add(key(child));
  }

  private static Path part(Path directory, String name) {
    if (!PortableFilename.valid(name)) {
      throw new IllegalArgumentException("Invalid ticket file component.");
    }
    return directory.resolve(name);
  }

  public void create() throws IOException {
    if (files.directory(entity)) {
      throw new FileAlreadyExistsException(entity.toString());
    }
    publish("create", root, Optional.empty());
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
    final TicketState current = files.events.load(root).state();
    // A removed child may be recreated with some of the same fields in this transaction.
    if (removals.isEmpty()) {
      writes.entrySet().removeIf(
          entry -> entry.getValue().equals(current.text().get(entry.getKey())));
    }
    if (!writes.isEmpty() || !removals.isEmpty() || !binaries.isEmpty()
        || !destination.equals(entity)) {
      publish(receipt.isPresent() ? "accept" : "update",
          files.requireTicketPath(ticket, destination), receipt);
    }
  }

  void delete() throws IOException {
    files.requireDirectory(entity);
    if (!entity.equals(root)) {
      removals.add(key(entity));
    }
    publish("delete", root, Optional.empty());
  }

  private String key(Path path) {
    return root.relativize(path).toString().replace('\\', '/');
  }

  private void publish(String operation, Path destination, Optional<Path> receipt)
      throws IOException {
    final boolean create = operation.equals("create") && root.equals(entity);
    final boolean delete = operation.equals("delete") && root.equals(entity);
    final TicketProjection before = create ? null : files.events.load(root);
    final long offset = create ? 0 : before.stamp().size();
    final TicketState state = create ? new TicketState() : before.state();
    final OffsetDateTime now = OffsetDateTime.now(clock);
    if (!delete && (create || TicketActivityFile.read(files, root).filter(
        time -> !now.isAfter(time)).isEmpty())) {
      writes.put(TicketActivityFile.NAME, new String(
          TicketYaml.bytes(new TicketActivityDbo(now)), UTF_8));
    }
    final TicketEvent event = new TicketEvent(1, state.sequence() + 1, ticket.value(),
        operation, writes, removals, binaries);
    final Plan plan = new Plan(operation, relative(root), relative(destination), offset,
        List.copyOf(binaries.values()), receipt.map(this::relative).orElse(null));
    final byte[] manifest = TicketYaml.bytes(plan);
    if (create) {
      files.createDirectories(root.getParent());
      Files.writeString(staged.resolve(".gitattributes"), TicketEvent.ATTRIBUTES, CREATE_NEW);
      event.stage(staged.resolve(TicketEvent.NAME));
    } else if (!delete) {
      event.stage(work.resolve("event.jsonl"));
    }
    publications.publish(ticket, () -> {
      checks.forEach(Runnable::run);
      Files.write(work.resolve("plan.yml"), manifest, CREATE_NEW);
      committing = true;
      if (delete) {
        TicketFiles.move(root, work.resolve("old"));
        files.events.forget(root);
      } else {
        if (create) {
          TicketFiles.move(staged, root);
        } else {
          append(offset, destination, receipt);
        }
        state.apply(event);
        files.events.committed(root, destination, state);
      }
      Files.createFile(work.resolve("committed"));
      committing = false;
      publication = delete || receipt.isPresent() ? Optional.empty() : Optional.of(destination);
      return null;
    });
  }

  private void append(long offset, Path destination, Optional<Path> receipt)
      throws IOException {
    for (final String name : binaries.values()) {
      final Path payload = root.resolve(name);
      files.events.disk.createDirectories(payload.getParent());
      TicketFiles.move(staged.resolve(name), payload);
    }
    files.events.disk.requireFile(root.resolve(TicketEvent.NAME));
    TicketEvent.publish(work.resolve("event.jsonl"), root.resolve(TicketEvent.NAME), offset);
    if (!root.equals(destination)) {
      TicketFiles.move(root, destination);
    }
    if (receipt.isPresent()) {
      TicketFiles.move(work.resolve("receipt"), receipt.orElseThrow());
    }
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

  private record Plan(String operation, String source, String destination, long offset,
                      List<String> payloads, String receipt) {
  }

  public final class Staged {
    private final Path directory;

    private Staged(Path directory) {
      this.directory = directory;
    }

    public void text(String name, String content) throws IOException {
      if (!UTF_8.newEncoder().canEncode(content)) {
        throw new IOException("Invalid UTF-8 ticket text");
      }
      if (writes.putIfAbsent(key(part(directory, name)), content) != null) {
        throw new FileAlreadyExistsException(name);
      }
    }

    public void yaml(String name, Object value) throws IOException {
      text(name, new String(TicketYaml.bytes(value), UTF_8));
    }

    public void remove(String name) {
      removals.add(key(part(directory, name)));
    }

    public long upload(String name, InputStream content) throws IOException {
      final InputStream source = gitBacked() ? BoardFileSize.limit(content) : content;
      final Path path = part(directory, name);
      final String logical = key(path);
      final String ref = files.events.disk.occupied(path)
          ? "versions/" + UUID.randomUUID() + "/" + name : logical;
      final Path target = staged.resolve(ref);
      files.createDirectories(target.getParent());
      binaries.put(logical, ref);
      return Files.copy(source, target);
    }
  }
}
