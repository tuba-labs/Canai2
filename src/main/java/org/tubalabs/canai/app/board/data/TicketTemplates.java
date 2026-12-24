package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.template.InvalidTemplateField;
import org.tubalabs.canai.board.ticket.template.TemplateSnapshot;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Templates stay local to the registration, including unrestricted task descriptions. */
@Service
@RequiredArgsConstructor
@Slf4j
public class TicketTemplates {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final Map<String, List<TicketTemplateDbo>> cached = new HashMap<>();

  @EventListener(OwnershipAcquired.class)
  synchronized void clear() {
    cached.clear();
  }

  private Path root(BoardBaseDbo board) {
    return boards.boardsDirectory().resolve(board.id()).resolve("ticket-templates");
  }

  private TemplateSnapshot snapshot(BoardBaseDbo board, UUID id) throws IOException {
    return new TemplateSnapshot(new RepositoryFiles(boards.boardsDirectory()),
        root(board).resolve(id.toString()));
  }

  public synchronized List<TicketTemplateDbo> list(BoardBaseDbo board) throws IOException {
    if (!cached.containsKey(board.id())) {
      final RepositoryFiles files = new RepositoryFiles(boards.boardsDirectory());
      final List<TicketTemplateDbo> list = new ArrayList<>();
      for (final Path directory : files.entries(root(board))) {
        final TemplateSnapshot snapshot = new TemplateSnapshot(files, directory);
        if (files.regular(snapshot.header())) {
          final TicketTemplateDbo fields = snapshot.metadata();
          if (!directory.getFileName().toString().equals(fields.id().toString())) {
            throw new IOException("Invalid template identity.");
          }
          list.add(fields);
        }
      }
      list.sort(Comparator.comparing(TicketTemplateDbo::name, String.CASE_INSENSITIVE_ORDER));
      cached.put(board.id(), List.copyOf(list));
    }
    return cached.get(board.id());
  }

  public synchronized TicketTemplate load(BoardBaseDbo board, UUID id) throws IOException {
    final TemplateSnapshot snapshot = snapshot(board, id);
    if (!snapshot.files().regular(snapshot.header())) {
      throw new IllegalArgumentException("Template unavailable. Refresh the list.");
    }
    final TicketTemplate saved = snapshot.read();
    if (saved.categories().isEmpty()) {
      return saved;
    }
    final CategoryAliases index = memories.forBoard(board).aliases();
    final List<String> ids = saved.categories().stream().map(index::original)
        .map(value -> index.byId().containsKey(value) ? value : index.reference(value)).toList();
    if (!ids.equals(saved.categories())) {
      snapshot.bindCategories(saved.fields().revision(), ids);
    }
    return categories(saved, index.selection(ids));
  }

  public TicketTemplate available(BoardBaseDbo board, UUID id) throws IOException {
    final TicketTemplate template = load(board, id);
    final TicketTemplateDbo fields = template.fields();
    if (fields.ticketType() == TicketType.YOLO && !settings.yolo(board).enabled()) {
      throw new IllegalArgumentException("YOLO is disabled. Edit the template.");
    }
    for (final EngineChoice engine : new EngineChoice[] {
        fields.designEngine(), fields.implementationEngine()}) {
      if (engine != null && harnesses.find(engine.harness()).filter(Harness::enabled).isEmpty()) {
        throw new IllegalArgumentException("Template engine unavailable. Edit the template.");
      }
    }
    if (template.categories().isEmpty()) {
      return template;
    }
    final List<String> available = memories.forBoard(board).listCategories();
    final List<String> categories = memories.aliases(board).selection(template.categories());
    if (!available.containsAll(categories)) {
      throw new IllegalArgumentException("Template category unavailable. Edit the template.");
    }
    return new TicketTemplate(fields.toBuilder().categories(categories.size()).build(),
        template.goals(), categories);
  }

  public synchronized void save(BoardBaseDbo board, TicketTemplate template,
      Optional<UUID> previous) throws IOException {
    final TicketTemplateDbo fields = template.fields();
    if (list(board).stream().anyMatch(other -> !other.id().equals(fields.id())
        && other.name().equalsIgnoreCase(fields.name()))) {
      throw new InvalidTemplateField("templateName", "Use a different template name.");
    }
    final TemplateSnapshot snapshot = checked(board, fields.id(), previous);
    snapshot.save(template.categories().isEmpty() ? template
        : categories(template, memories.forBoard(board).aliases()
            .references(template.categories())));
    cached.remove(board.id());
    previous.ifPresent(revision -> discard(snapshot, revision));
  }

  private static TicketTemplate categories(TicketTemplate template, List<String> values) {
    return new TicketTemplate(template.fields().toBuilder().categories(values.size()).build(),
        template.goals(), values);
  }

  public synchronized void delete(BoardBaseDbo board, UUID id, UUID revision) throws IOException {
    final TemplateSnapshot snapshot = checked(board, id, Optional.of(revision));
    Files.delete(snapshot.header());
    cached.remove(board.id());
    discard(snapshot, revision);
  }

  private TemplateSnapshot checked(BoardBaseDbo board, UUID id, Optional<UUID> previous)
      throws IOException {
    final TemplateSnapshot snapshot = snapshot(board, id);
    final Optional<UUID> current = snapshot.files().regular(snapshot.header())
        ? Optional.of(snapshot.metadata().revision()) : Optional.empty();
    if (!current.equals(previous)) {
      throw new IllegalArgumentException("This template changed. Reopen it before saving.");
    }
    return snapshot;
  }

  private void discard(TemplateSnapshot snapshot, UUID revision) {
    try {
      final Path folder = snapshot.directory().resolve(revision.toString());
      if (snapshot.files().directory(folder)) {
        remove(snapshot.files(), folder);
      }
    } catch (final IOException error) {
      log.warn("Could not remove obsolete template values", error);
    }
  }

  private void remove(RepositoryFiles files, Path directory) throws IOException {
    for (final Path entry : files.entries(directory)) {
      if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
        remove(files, entry);
      } else {
        files.requireFile(entry);
        Files.delete(entry);
      }
    }
    Files.delete(directory);
  }
}
