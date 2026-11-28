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
import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketId;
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
  private final List<String> removals = new ArrayList<>();
  private boolean committing;

  TicketWrite(TicketFiles files, TicketId ticket, Path work, Path entity) throws IOException {
    this.files = files;
    this.ticket = ticket;
    this.work = work;
    this.entity = entity;
    staged = Files.createDirectory(work.resolve("new"));
    previous = work.resolve("old");
  }

  public void text(String name, String content) throws IOException {
    Files.writeString(part(staged, name), content, UTF_8, CREATE_NEW);
  }

  public void yaml(String name, Object value) throws IOException {
    bytes(name, TicketYaml.bytes(value));
  }

  private void bytes(String name, byte[] content) throws IOException {
    Files.write(part(staged, name), content, CREATE_NEW);
  }

  public long upload(String storedName, InputStream content) throws IOException {
    return Files.copy(content, part(staged, storedName));
  }

  public void remove(String name) {
    part(entity, name);
    removals.add(name);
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
    manifest("create", entity, List.of());
    TicketFiles.move(staged, entity);
    published();
  }

  public void update() throws IOException {
    update(entity);
  }

  public void update(Path destination) throws IOException {
    files.requireDirectory(entity);
    if (!destination.equals(entity)) {
      files.requireTicketPath(ticket, destination);
      files.createDirectories(destination.getParent());
      if (files.directory(destination)) {
        throw new FileAlreadyExistsException(destination.toString());
      }
    }
    final List<String> changed = prepareFiles();
    manifest("update", destination, changed);
    for (final String name : removals) {
      TicketFiles.move(entity.resolve(name), previous.resolve(name));
    }
    for (final String name : changed) {
      replace(staged.resolve(name), entity.resolve(name));
    }
    if (!destination.equals(entity)) {
      TicketFiles.move(entity, destination);
    }
    published();
  }

  private List<String> prepareFiles() throws IOException {
    Files.createDirectory(previous);
    final List<String> changed = new ArrayList<>();
    for (final Path candidate : files.entries(staged)) {
      final String name = candidate.getFileName().toString();
      final Path current = entity.resolve(name);
      if (!files.regular(current)) {
        changed.add(name);
      } else if (Files.mismatch(candidate, current) != -1) {
        Files.copy(current, previous.resolve(name));
        changed.add(name);
      }
    }
    for (final String name : removals) {
      files.requireFile(entity.resolve(name));
    }
    return changed;
  }

  void delete() throws IOException {
    files.requireDirectory(entity);
    manifest("delete", entity, List.of());
    TicketFiles.move(entity, previous);
    published();
  }

  private void published() throws IOException {
    Files.createFile(work.resolve("committed"));
    committing = false;
  }

  private static void replace(Path source, Path current) throws IOException {
    try {
      Files.move(source, current, StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } catch (final AtomicMoveNotSupportedException e) {
      Files.move(source, current, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private void manifest(String operation, Path destination,
      List<String> writes) throws IOException {
    final Plan plan = new Plan(operation, relative(entity), relative(destination), writes,
        removals);
    Files.write(work.resolve("plan.yml"), TicketYaml.bytes(plan), CREATE_NEW);
    committing = true;
  }

  private String relative(Path path) {
    return files.root().relativize(path).toString().replace('\\', '/');
  }

  @Override
  public void close() throws IOException {
    if (!committing) {
      TicketTransactions.discard(files, work);
    }
  }

  private record Plan(String operation, String source, String destination, List<String> writes,
                      List<String> removals) {
  }
}
