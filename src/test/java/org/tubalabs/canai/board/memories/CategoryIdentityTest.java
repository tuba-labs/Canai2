package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.tools.CanaiDirectory;

class CategoryIdentityTest extends TicketRepositoryFixture {
  private MemoryService reopen() throws IOException {
    open();
    final MemoryService catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    return catalog;
  }

  @Test
  void resumesWithAllocatedIdsAndNormalizesBothActiveAndArchivedLinks() throws IOException {
    final TicketId active = create().id();
    final TicketDbo archived = create();
    store.categories().add(active, "Missing", "User");
    store.categories().add(active, "Earlier", "User");
    store.categories().add(archived.id(), "Ｕｉ", "User");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final Path directory = Files.createDirectories(checkout.resolve(CanaiDirectory.NAME)
        .resolve("memories"));
    Files.writeString(directory.resolve(".categories.yml"), "categories: [ui, UI, Other]\n");
    Files.writeString(directory.resolve("entry.md"), "Rules\nKeep bytes.");
    final MemoryFiles files = MemoryFiles.products(checkout);
    files.instructions().save(new CategoryInstructionsDbo("Docs", "Explain."));
    for (final String key : List.of("Earlier", "Old")) {
      final String target = key.equals("Earlier") ? "Old" : "ui";
      final UUID alias = UUID.nameUUIDFromBytes(MemoryCategoryName.key(key).getBytes(UTF_8));
      Files.writeString(directory.resolve(".categories/" + alias + ".alias"),
          "{\"retired\":\"" + key + "\",\"survivor\":\"" + target + "\"}");
    }
    final UUID allocated = files.registry().create("ui").id();
    // Simulate a stop after persisting an ID, then prevent the ticket phase from finishing.
    final MemoryService partial = MemoryService.products(checkout);
    final CategoryAliases assigned = partial.aliases();
    store.readSnapshot(active, () -> {
      assertThatThrownBy(() -> store.resolveCategoriesWith(partial))
          .isInstanceOf(IOException.class);
      return null;
    });
    final MemoryService migrated = reopen();
    assertThat(migrated.listCategories()).containsExactly("Docs", "Other", "Rules", "ui");
    assertThat(assigned.byId()).hasSize(4);
    assertThat(migrated.aliases()).isEqualTo(assigned);
    assertThat(assigned.reference("Earlier")).isEqualTo(allocated.toString());
    for (final TicketId ticket : List.of(active, archived.id())) {
      assertThat(store.categoryLinks(ticket)).extracting(TicketMemoryCategoryDbo::categoryId)
          .contains(allocated.toString());
    }
    assertThat(store.unresolvedMemories(migrated)).hasSize(1);
    final UUID docs = assigned.primary("Docs").orElseThrow();
    assertThatThrownBy(() -> migrated.renameCategory(docs, "Docs", " OLD "))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(reopen().aliases()).isEqualTo(assigned);
    migrated.renameCategory(allocated, "ui", "Interface");
    assertThat(reopen().aliases().canonical("Earlier")).isEqualTo("Interface");
  }

  @Test
  void renameChangesOnlyOneRecordAndProtectsConcurrentSettings() throws IOException {
    final MemoryService catalog = reopen();
    final MemoryDbo entry = catalog.createProduct("Title", List.of("ui"), "Body");
    final LessonService lessons = new LessonService(checkout, catalog);
    final LessonDbo lesson = lessons.create("Tip", "Advice", List.of("ui"), Optional.empty());
    final UUID id = catalog.aliases().primary("ui").orElseThrow();
    catalog.createCategory("Other");
    final TicketId active = create().id();
    final TicketDbo archived = create();
    store.categories().add(active, "ui", "User");
    store.categories().add(archived.id(), "ui", "User");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final MemoryService concurrent = MemoryService.products(checkout);
    concurrent.saveCategory("ui", "", "", "Check spacing", "#123456");
    catalog.refresh();
    final KnowledgeVersion version = catalog.current();
    final Map<Path, String> before = contents(id);
    for (final String invalid : List.of("", "a,b", "x".repeat(257), "two\nlines", " OTHER ")) {
      assertThatThrownBy(() -> catalog.renameCategory(id, "ui", invalid))
          .isInstanceOfAny(IllegalArgumentException.class, MemoryReviewConflict.class);
    }
    for (final String name : List.of("UI", "Design")) {
      final String expected = catalog.aliases().canonical(id.toString());
      assertThat(catalog.renameCategory(id, expected, name)).isEqualTo(name);
      assertThat(catalog.aliases().primary(name)).contains(id);
      assertThat(catalog.categoryInstructions(List.of(name)).getFirst().markdown())
          .isEqualTo("Check spacing");
      assertThat(catalog.categoryColors().get(MemoryCategoryName.key(name)).rgb())
          .isEqualTo("#123456");
      assertThat(catalog.find(entry.entryId()))
          .contains(entry.toBuilder().category(List.of(name)).build());
      assertThat(lessons.list())
          .containsExactly(lesson.toBuilder().categories(List.of(name)).build());
      assertThat(new TicketSearch(store).search(new TicketFilter(Optional.empty(),
          Optional.of(name), Optional.empty()), Optional.empty(), 20).tickets()).hasSize(2);
      assertThat(contents(id)).isEqualTo(before);
    }
    assertThatThrownBy(() -> concurrent.renameCategory(id, "ui", "Lost"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(KnowledgeVersion.read(checkout, version.revision())).isEqualTo(version);
    assertThat(reopen().listCategories()).containsExactly("Design", "Other");
  }

  private Map<Path, String> contents(UUID except) throws IOException {
    final Map<Path, String> data = new HashMap<>();
    try (final Stream<Path> paths = Files.walk(checkout)) {
      for (final Path path : paths.filter(Files::isRegularFile).toList()) {
        if (!path.getFileName().toString().equals(except + ".category")) {
          data.put(path, Files.readString(path));
        }
      }
    }
    return data;
  }

  @Test
  void onlyOneConcurrentRenameCanPublishTheReviewedName() throws Exception {
    final MemoryService catalog = reopen();
    catalog.createCategory("ui");
    catalog.saveCategory("ui", "", "", "Keep", "#123456");
    final UUID id = catalog.aliases().primary("ui").orElseThrow();
    final CyclicBarrier start = new CyclicBarrier(2);
    final List<Callable<String>> requests = List.of("UI", "Design").stream()
        .<Callable<String>>map(name -> () -> {
          start.await();
          try {
            return catalog.renameCategory(id, "ui", name);
          } catch (final MemoryReviewConflict stale) {
            return "";
          }
        }).toList();
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<String>> results = workers.invokeAll(requests);
      final String first = results.getFirst().get();
      final String last = results.getLast().get();
      assertThat(first.isEmpty()).isNotEqualTo(last.isEmpty());
      final String saved = first.isEmpty() ? last : first;
      final MemoryService opened = reopen();
      assertThat(opened.listCategories()).containsExactly(saved);
      assertThat(opened.aliases().primary(saved)).contains(id);
      assertThat(opened.categoryInstructions(List.of(saved)).getFirst().markdown())
          .isEqualTo("Keep");
      assertThat(opened.categoryColors().get(MemoryCategoryName.key(saved)).rgb())
          .isEqualTo("#123456");
    }
  }

  @Test
  void resumesBetweenTransferringAnInheritedIdAndItsOwner() throws IOException {
    final MemoryService catalog = reopen();
    for (final String name : List.of("A", "B", "C")) {
      catalog.createCategory(name);
    }
    final UUID inherited = catalog.aliases().primary("A").orElseThrow();
    final UUID owner = catalog.aliases().primary("C").orElseThrow();
    final TicketId ticket = create().id();
    store.categories().add(ticket, "A", "User");
    catalog.mergeCategory("A", "", "", "B");
    final MemoryFiles files = MemoryFiles.products(checkout);
    final CategoryMergeFiles journal = files.instructions().merges();
    journal.prepare(new CategoryMergeDbo(new CategoryInstructionsDbo("B", ""),
        new CategoryInstructionsDbo("C", ""), "").toBuilder()
        .version(catalog.current().revision()).retiredColor("").build());
    files.registry().save(new CategoryDbo(inherited, owner, null));
    final MemoryService recovered = reopen();
    assertThat(recovered.listCategories()).containsExactly("C");
    assertThat(recovered.aliases().byId()).hasSize(3);
    assertThat(recovered.aliases().byId().values()).extracting(CategoryDbo::id)
        .containsOnly(owner);
    assertThat(store.categories().find(ticket, "C")).isPresent();
    assertThat(journal.pending()).isEmpty();
    assertThat(reopen().aliases()).isEqualTo(recovered.aliases());
  }

  @Test
  void flattensInheritedIdsAndRetiresAllOfThemOnDelete() throws IOException {
    final MemoryService catalog = reopen();
    final Map<String, UUID> ids = new HashMap<>();
    for (final String name : List.of("A", "B", "C", "D", "E")) {
      catalog.createCategory(name);
      ids.put(name, catalog.aliases().primary(name).orElseThrow());
    }
    final TicketId ticket = create().id();
    for (final String name : List.of("A", "B", "C", "D")) {
      store.categories().add(ticket, name, "User");
    }
    final List<TicketMemoryCategoryDbo> links = store.categoryLinks(ticket);
    catalog.mergeCategory("D", "", "", "A");
    catalog.mergeCategory("E", "", "", "C");
    final MemoryService stale = MemoryService.products(checkout);
    final String revision = new CategoryRemoval(store, catalog).review("A").revision();
    catalog.mergeCategory("A", "", "", "B");
    catalog.mergeCategory("B", "", "", "C");
    final MemoryService merged = reopen();
    assertThat(merged.listCategories()).containsExactly("C");
    assertThat(merged.aliases().byId()).hasSize(5);
    for (final UUID id : ids.values()) {
      assertThat(merged.aliases().byId().get(id.toString()).id()).isEqualTo(ids.get("C"));
    }
    assertThat(store.categoryLinks(ticket)).containsExactlyInAnyOrderElementsOf(links);
    assertThat(store.categories().list(ticket)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactly("C");
    merged.createCategory("A");
    assertThat(merged.aliases().primary("A").orElseThrow()).isNotEqualTo(ids.get("A"));
    assertThat(store.categories().find(ticket, "A")).isEmpty();
    assertThatThrownBy(() -> merged.renameCategory(ids.get("A"), "A", "Bad"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThatThrownBy(() -> stale.saveCategoryInstructions("A", "Wrong owner", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    final CategoryRemoval removal = new CategoryRemoval(store, merged);
    assertThatThrownBy(() -> removal.remove("A", revision, Optional.empty()))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(merged.categoryInstructions(List.of("C")).getFirst().markdown()).isEmpty();
    store.categories().remove(ticket, "C");
    assertThat(store.categoryLinks(ticket)).isEmpty();
    store.categories().add(ticket, ids.get("D").toString(), "User");
    assertThat(store.categoryLinks(ticket)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactly(ids.get("C").toString());
    removal.remove("C", removal.review("C").revision(), Optional.empty());
    final MemoryService deleted = reopen();
    assertThat(deleted.aliases().byId()).hasSize(1);
    assertThat(store.unresolvedMemories(deleted)).hasSize(1);
  }
}
