package org.tubalabs.canai.board.knowledge.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result.DISCOVERED;
import static org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result.OMITTED;
import static org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result.UNKNOWN;
import static org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result.USED;
import static org.tubalabs.canai.board.knowledge.usage.UsageFiles.JSON;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result;
import org.tubalabs.canai.board.memories.CategoryRemoval;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

class ObservationMigrationTest extends TicketRepositoryFixture {
  private MemoryService catalog;
  private MemoryDbo product;
  private TicketDbo ticket;
  private Path root;
  private UUID original;
  private EntryVersionDbo text;

  @BeforeEach
  void usage() throws IOException {
    catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    product = catalog.createProduct("Filters", List.of("View"), "Remember filters");
    text = EntryVersionDbo.product(product);
    original = catalog.aliases().primary("View").orElseThrow();
    ticket = create();
    root = checkout.resolve(CanaiDirectory.NAME).resolve("knowledge/.usage");
  }

  @Test
  void migratesArchivedExchangesByTheirOwnSnapshotAndKeepsEveryVersion() throws IOException {
    final KnowledgeVersion first = catalog.current();
    final KnowledgeStatistics statistics = new KnowledgeStatistics(checkout);
    statistics.rate(first.snapshot(), UUID.randomUUID(), Map.of(product.entryId(), 4));
    legacy(first, USED);
    catalog.renameCategory(original, "View", "Screen");
    legacy(catalog.current(), OMITTED);
    catalog.createCategory("UI");
    catalog.mergeCategory("Screen", "", "", "UI");
    final UUID owner = catalog.aliases().primary("UI").orElseThrow();
    legacy(catalog.current(), UNKNOWN);
    final CategoryRemoval removal = new CategoryRemoval(store, catalog);
    catalog.createCategory("Other");
    removal.remove("UI", removal.review("UI").revision(), Optional.of("Other"));
    catalog.createCategory("View");
    final UUID moved = catalog.aliases().primary("Other").orElseThrow();
    final MemoryDbo next = catalog.find(product.entryId()).orElseThrow()
        .toBuilder().memory("Restore filters").build();
    catalog.saveMemory(next);
    final EntryVersionDbo current = EntryVersionDbo.product(next);
    legacy(catalog.current(), DISCOVERED);
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
    final List<VersionStatistics> before = statistics.compare(current);
    assertThat(before).hasSize(2);
    assertThat(before.getFirst().discovered()).isOne();
    assertThat(before.getLast().supplied()).isEqualTo(3);
    assertThat(before.getLast().percentage()).contains(50L);
    assertThat(before.getLast().generality()).contains(4);

    open();
    KnowledgeStatistics.migrate(store);
    KnowledgeStatistics.migrate(store);
    assertThat(new KnowledgeStatistics(checkout).compare(current)).isEqualTo(before);
    assertThat(Files.readAllLines(part(original))).hasSize(2);
    assertThat(Files.readString(part(owner))).contains("UNKNOWN");
    assertThat(Files.readString(part(moved))).contains("DISCOVERED");
    assertThat(part(catalog.aliases().primary("View").orElseThrow())).doesNotExist();
    assertThat(new LegacyObservations(new RepositoryFiles(checkout), root).all()).isEmpty();
    assertThat(KnowledgeVersion.read(checkout, first.revision())).isEqualTo(first);
  }

  @Test
  void retainsSourcesOnFailedVerificationAndResumesFromOverlappingFiles() throws IOException {
    final KnowledgeVersion pin = catalog.current();
    final Path first = legacy(pin, USED);
    final Path second = legacy(pin, OMITTED);
    final String row = Files.readString(first);
    final Path destination = part(original);
    Files.createDirectories(destination.getParent());
    Files.writeString(destination, row.replace("USED", "UNKNOWN") + "\n");
    assertThatThrownBy(() -> KnowledgeStatistics.migrate(store))
        .isInstanceOf(IOException.class).hasMessageContaining("verify migrated");
    assertThat(first).hasContent(row);
    assertThat(second).exists();

    Files.writeString(destination, row + "\n" + Files.readString(second) + "\n");
    Files.delete(second);
    open();
    final KnowledgeStatistics reopened = new KnowledgeStatistics(checkout);
    assertThat(reopened.compare(text).getFirst().supplied()).isEqualTo(2);
    KnowledgeStatistics.migrate(store);
    assertThat(first).doesNotExist();
    assertThat(Files.readAllLines(destination)).hasSize(2);
    assertThat(reopened.compare(text).getFirst().percentage()).contains(50L);
  }

  @Test
  void completesMigratedPendingUsageAndDiscardsOnlyTheVerifiedOverlap() throws IOException {
    final KnowledgeVersion pin = catalog.current();
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(), PromptType.DESIGN,
        ENGINE, "Prompt", Optional.of(pin.revision()));
    final ObservationDbo pending = new ObservationDbo(text.entry(), text.version(), ticket.id(),
        request.id(), request.type(), ENGINE, request.timestamp(), Optional.empty(), UNKNOWN);
    final Path source = writeLegacy(pending);
    KnowledgeStatistics.migrate(store);
    assertThat(source).doesNotExist();
    final KnowledgeStatistics statistics = new KnowledgeStatistics(checkout);
    assertThat(statistics.compare(text).getFirst().history()).containsExactly(pending);
    final TicketPromptResponseDbo reply = new TicketPromptResponseDbo(ticket.id(), request.id(),
        true, "{\"usedKnowledge\":[\"" + product.entryId() + "\"]}",
        request.timestamp().plusSeconds(1), Optional.empty(), Optional.empty(), Optional.empty());
    statistics.observe(pin, Set.of(product.entryId()), request, Optional.of(reply));
    writeLegacy(pending);
    KnowledgeStatistics.migrate(store);
    statistics.observe(pin, Set.of(product.entryId()), request, Optional.empty());
    assertThat(source).doesNotExist();
    assertThat(statistics.compare(text).getFirst().used()).isOne();
    assertThat(Files.readAllLines(part(original))).hasSize(1);
  }

  @Test
  void waitsForMissingRevisionInsteadOfGuessingFromToday() throws IOException {
    final KnowledgeVersion pin = catalog.current();
    final Path source = legacy(pin, USED);
    final Path snapshot = root.resolveSibling(".revisions").resolve(pin.revision() + ".json");
    final Path backup = Files.move(snapshot, checkout.resolve("backup"));
    KnowledgeStatistics.migrate(store);
    assertThat(source).exists();
    assertThat(part(original)).doesNotExist();
    assertThat(new KnowledgeStatistics(checkout).compare(text).getFirst().used()).isOne();
    Files.move(backup, snapshot);
    KnowledgeStatistics.migrate(store);
    assertThat(source).doesNotExist();
    assertThat(Files.readAllLines(part(original))).hasSize(1);
  }

  private Path part(UUID id) {
    return root.resolve("categories").resolve(id + ".00000001.jsonl");
  }

  private Path legacy(KnowledgeVersion pin, Result result) throws IOException {
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(), PromptType.DESIGN,
        ENGINE, "Prompt", Optional.of(pin.revision()));
    final EntryVersionDbo version = EntryVersionDbo.product(pin.snapshot().products()
        .get(product.entryId()));
    new UsageFiles(checkout).retain(version);
    final OffsetDateTime at = OffsetDateTime.parse("2026-12-04T12:30:15.009876543+05:30");
    final ObservationDbo row = new ObservationDbo(version.entry(), version.version(), ticket.id(),
        request.id(), request.type(), ENGINE, at, Optional.of(at.plusSeconds(3)), result);
    return writeLegacy(row);
  }

  private Path writeLegacy(ObservationDbo row) throws IOException {
    final Path folder = root.resolve(row.entry().toString()).resolve(row.version().toString())
        .resolve("history");
    return Files.writeString(Files.createDirectories(folder).resolve(row.exchange() + ".json"),
        JSON.writeValueAsString(row));
  }
}
