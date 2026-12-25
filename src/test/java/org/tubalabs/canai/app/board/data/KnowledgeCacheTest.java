package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;

class KnowledgeCacheTest {
  @Test
  void manualRefreshTargetsOneCatalogAtATime(@TempDir Path home) throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "one", "source");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final BoardCaches caches = new BoardCaches(mock(BoardTicketMaintenance.class), manager,
        mock(BoardSkills.class), mock(InvestigationManager.class), mock(BoardProblemCache.class),
        mock(BoardMcpStatus.class));
    final MemoryService products = manager.forBoard(board);
    final LessonService lessons = manager.lessonsForBoard(board);
    final MemorySuggestionService reviews = manager.suggestionsForBoard(board);
    final BoardBaseDbo other = register(boards, "two", "second");
    final MemoryService otherProducts = manager.forBoard(other);
    final BoardMemoryManager external = new BoardMemoryManager(boards);
    external.forBoard(other).createProduct("Second", List.of("UI"), "Other");
    external.forBoard(board).createProduct("Title", List.of("UI"), "New");
    external.lessonsForBoard(board).create("Advice", "New", List.of("Other"), Optional.empty());
    external.suggestionsForBoard(board).submit(proposal("New"), Optional.empty());

    caches.empty(board, "knowledge");
    assertThat(products.getMemories()).hasSize(1);
    assertThat(lessons.display()).isEmpty();
    assertThat(reviews.queue().size()).isZero();
    caches.empty(board, "lessons");
    assertThat(lessons.display()).hasSize(1);
    assertThat(reviews.queue().size()).isZero();
    caches.empty(board, "reviews");
    assertThat(reviews.queue().size()).isOne();
    assertThat(otherProducts.getMemories()).isEmpty();
    caches.empty(other, "knowledge");
    assertThat(otherProducts.getMemories()).extracting(MemoryDbo::memory).containsExactly("Other");
    assertThat(products.getMemories()).extracting(MemoryDbo::memory).containsExactly("New");
  }

  @Test
  void readsEveryCatalogFromMemoryAfterOpeningTheBoard(@TempDir Path home) throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "one", "source");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final MemoryService products = manager.forBoard(board);
    final MemoryDbo entry = products.createProduct("Title", List.of("UI"), "Body");
    products.createCategory("Empty");
    products.saveCategoryInstructions("UI", "Instructions", "");
    final LessonDbo lesson = manager.lessonsForBoard(board)
        .create("Summary", "Content", List.of("Testing"), Optional.empty());
    final TicketId ticket = new TicketId("CA-261218-ABC234");
    final MemorySuggestionService reviews = manager.suggestionsForBoard(board);
    final UUID rejected = reviews.submit(proposal("First"), Optional.of(ticket));
    reviews.reject(rejected);
    final UUID pending = reviews.submit(proposal("Second"), Optional.of(ticket));
    final Path root = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME);
    final List<String> calls = new ArrayList<>();
    try (final MockedStatic<Files> ignored = mockStatic(Files.class, invocation -> {
      final Object[] arguments = invocation.getArguments();
      if (arguments.length > 0 && arguments[0] instanceof Path path && path.startsWith(root)) {
        calls.add(invocation.getMethod().getName());
      }
      return invocation.callRealMethod();
    })) {
      manager.loadRegisteredBoards(new OwnershipAcquired(true));
      final KnowledgeVersion version = manager.current(board);
      assertThat(calls).contains("list", "newInputStream");
      calls.clear();
      for (int i = 0; i < 3; i++) {
        final MemoryService catalog = manager.forBoard(board);
        assertThat(catalog.getMemories()).containsExactly(entry);
        assertThat(catalog.find(entry.entryId())).contains(entry);
        assertThat(catalog.repositoryPath(entry.memoryId())).isPresent();
        assertThat(catalog.getMemoriesByCategory(List.of("ui"))).containsExactly(entry);
        assertThat(catalog.categoryInstructions(List.of("ui")).getFirst().markdown())
            .isEqualTo("Instructions");
        assertThat(catalog.listCategories()).containsExactly("Empty", "Testing", "UI");
        assertThat(manager.displayCategories(board)).contains(catalog.listCategories());
        final LessonService lessons = manager.lessonsForBoard(board);
        assertThat(lessons.list()).containsExactly(lesson);
        assertThat(lessons.byCategory(" testing ")).containsExactly(lesson);
        assertThat(lessons.find(lesson.entryId())).contains(lesson);
        final MemorySuggestionService queue = manager.suggestionsForBoard(board);
        assertThat(queue.queue().next().orElseThrow().suggestion().id()).isEqualTo(pending);
        assertThat(queue.pending(ticket)).hasSize(1);
        assertThat(queue.reviewCounts().pending()).isOne();
        assertThat(queue.history().getFirst().id()).isEqualTo(rejected);
        assertThat(queue.snapshot()).isSameAs(version.snapshot());
        assertThat(manager.current(board)).isSameAs(version);
      }
      assertThat(calls).isEmpty();
    }
  }

  @Test
  void capturesOnlyChangedInputsAndPreservesSavedVersions(@TempDir Path home) throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "one", "source");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final MemoryService products = manager.forBoard(board);
    final MemorySuggestionService reviews = manager.suggestionsForBoard(board);
    final KnowledgeVersion initial = manager.current(board);
    final UUID reject = reviews.submit(proposal("Rejected"), Optional.empty());
    final UUID accept = reviews.submit(proposal("Approved"), Optional.empty());
    assertThat(manager.current(board)).isSameAs(initial);
    reviews.reject(reject);
    assertThat(manager.current(board)).isSameAs(initial);
    reviews.accept(accept, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, "Approved", false));
    final KnowledgeVersion accepted = manager.current(board);
    assertThat(accepted.snapshot().products().values()).extracting(MemoryDbo::memory)
        .containsExactly("Approved");
    products.saveCategoryInstructions("Review", "Instruction only", "");
    assertThat(manager.current(board)).isSameAs(accepted);
    products.createCategory("Added");
    final KnowledgeVersion categorized = manager.current(board);
    assertThat(categorized.categories()).containsExactly("Added", "Review");
    assertThat(categorized.revision()).isNotEqualTo(accepted.revision());
    final LessonService lessons = manager.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Advice", "First", List.of("UI"), Optional.empty());
    final KnowledgeVersion before = manager.current(board);
    lessons.update(lesson.entryId(), "Advice", "Second", List.of("UI"));
    assertThat(manager.current(board).revision()).isNotEqualTo(before.revision());
    lessons.delete(lesson.entryId());
    assertThat(manager.current(board)).isEqualTo(categorized);
    products.deleteMemory(products.getMemories().iterator().next());
    assertThat(manager.current(board).snapshot().products()).isEmpty();
    assertThat(manager.revision(board, before.revision())).isEqualTo(before);
    assertThat(manager.revision(board, accepted.revision())).isEqualTo(accepted);
  }

  @Test
  void transferReopensAllServicesAndFailedRefreshKeepsTheOldView(@TempDir Path home)
      throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "one", "source");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final MemoryService products = manager.forBoard(board);
    final LessonService lessons = manager.lessonsForBoard(board);
    final MemorySuggestionService reviews = manager.suggestionsForBoard(board);
    final KnowledgeVersion original = manager.current(board);
    final BoardMemoryManager incoming = new BoardMemoryManager(boards);
    incoming.forBoard(board).createProduct("Title", List.of("UI"), "New");
    final LessonDbo lesson = incoming.lessonsForBoard(board)
        .create("Advice", "New", List.of("Other"), Optional.empty());
    incoming.suggestionsForBoard(board).submit(proposal("New"), Optional.empty());
    final Path metadata = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME)
        .resolve("lessons").resolve(lesson.entryId().toString()).resolve("metadata.yml");
    final String saved = Files.readString(metadata);
    Files.writeString(metadata, "[");
    assertThatThrownBy(products::refresh).isInstanceOf(IOException.class);
    assertThat(manager.current(board)).isSameAs(original);
    assertThat(products.getMemories()).isEmpty();
    assertThat(lessons.list()).isEmpty();
    assertThat(reviews.queue().size()).isZero();
    assertThatThrownBy(() -> reviews.submit(proposal("Other"), Optional.empty()))
        .isInstanceOf(IOException.class);
    Files.writeString(metadata, saved);
    products.refresh();
    assertThat(products.getMemories()).hasSize(1);
    assertThat(lessons.list()).containsExactly(lesson);
    assertThat(reviews.queue().size()).isOne();
    incoming.lessonsForBoard(board).delete(lesson.entryId());
    incoming.suggestionsForBoard(board).reject(reviews.queue().next().orElseThrow()
        .suggestion().id());
    manager.loadRegisteredBoards(new OwnershipAcquired(false));
    assertThat(manager.lessonsForBoard(board).list()).isEmpty();
    assertThat(manager.suggestionsForBoard(board).history()).hasSize(1);
    assertThat(manager.current(board).categories()).containsExactly("UI");
  }

  private static MemoryProposal proposal(String body) {
    return new MemoryProposal.Create("proposal.md", List.of("Review"), body);
  }
}
