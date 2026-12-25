package org.tubalabs.canai.board.prompts;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.AuthorType;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.ManualClock;
import org.tubalabs.canai.tools.RepositoryYaml;

class TicketPromptContextTest extends BoardPromptFixture {
  private final ManualClock clock = new ManualClock(CLOCK.instant());
  private FileSystem files;

  @RegisterExtension
  final BeforeEachCallback promptCheckout = context -> {
    if (!context.getTags().contains("native-filesystem")) {
      files = Jimfs.newFileSystem(Configuration.unix());
      checkout = Files.createDirectory(files.getPath("/board"));
    }
  };

  @Override
  @BeforeEach
  protected void open() throws IOException {
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), clock, () -> DEFAULTS);
  }

  @AfterEach
  void closeCheckout() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  @Test
  void appliesTheCurrentBoardLimitToCachedProductsWithoutChangingTheirRevisions()
      throws IOException {
    final TicketId id = create().id();
    final String body = "📝".repeat(200);
    final MemoryDbo entry = MemoryDbo.draft("fact.md", List.of("Board"), body);
    memories.saveMemory(entry);
    store.categories().add(id, "Board", "Editor");
    prompts.templates().save(PromptType.DESIGN, "${productKnowledge}\nEND");
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final RenderedPrompt before = prompts.render(PromptType.DESIGN, input);
    assertThat(yaml(before).at("/productKnowledge/references/0/summary").asText())
        .isEqualTo("📝".repeat(160) + "…");
    settings = settings.toBuilder().maxFactCharacters(Optional.of(200)).build();
    final RenderedPrompt after = prompts.render(PromptType.DESIGN, input);
    assertThat(yaml(after).at("/productKnowledge/facts/0/content").asText()).isEqualTo(body);
    assertThat(after.contextRevision()).isEqualTo(before.contextRevision());
    settings = settings.toBuilder().maxFactCharacters(Optional.of(3)).build();
    assertThat(yaml(prompts.render(PromptType.DESIGN, input)).at("/productKnowledge/facts"))
        .isEmpty();
    assertThat(memories.find(entry.entryId()).orElseThrow().revision()).isEqualTo(entry.revision());
  }

  @Test
  @Tag("native-filesystem")
  void fullTicketUsesIndependentRecordsAndKeepsHistoricalQuestionsAndAnswers() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final String design = "# Design\n\nUse ${ticket.priority}.\n";
    store.design().saveDesign(id, design);
    final String comment = "First line\n  Keep ${ticket.title} literally.\n";
    store.comments().add(id, "Scheduler", comment, Optional.of(AuthorType.SYSTEM));
    store.categories().add(id, "Board", "Petter");
    memories.saveMemory(new MemoryDbo("fact.md", false, List.of("BOARD"), "", "Board fact."));
    memories.saveMemory(new MemoryDbo("layout.md", false, List.of("Other"), "",
        "Layout reference\n" + "Long section ".repeat(30)));
    store.memories().connect(id, "fact.md", "Petter");
    store.memories().connect(id, "layout.md", "Petter");
    store.memories().connect(id, "missing.md", "Petter");
    store.goals().add(id, 2, "Petter", "Second");
    store.goals().add(id, 1, "AI", "First");
    final String file = store.attachments().add(id, "User", "sketch.bin",
        "application/octet-stream", new ByteArrayInputStream(new byte[]{0, -1})).storedFilename();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(id, running.version(), "Which view?");
    final TicketInputDbo answered = store.input().answer(id, round.ticketVersion(), round.id(),
        "Both\nviews");
    final TicketInputDbo resumed = store.input().resume(id, answered.ticketVersion(), round.id());
    store.input().request(id, resumed.ticketVersion(), List.of("Width?", "Height?"));
    final BoardPromptService later = service(Clock.offset(CLOCK, Duration.ofDays(3)));
    later.templates().save(PromptType.DESIGN, "${fullTicket}\nEND");
    final JsonNode context = yaml(later.render(PromptType.DESIGN, new PromptInput.Saved(id)));
    assertThat(context.path("id").asText()).isEqualTo(id.value());
    assertThat(context.path("description").asText()).isEqualTo(ticket.text());
    assertThat(context.path("branchName").asText()).isEqualTo("canai/" + id);
    assertThat(context.path("createdAgo").asText()).isEqualTo("3 days");
    assertThat(context.path("lastEditedAgo").asText()).isEqualTo("3 days");
    assertThat(context.path("categories").get(0).asText()).isEqualTo("Board");
    assertThat(context.path("testableGoals")).extracting(JsonNode::asText)
        .containsExactly("First", "Second");
    assertThat(context.has("memories")).isFalse();
    assertThat(context.at("/productKnowledge/facts")).hasSize(1);
    assertThat(context.at("/productKnowledge/facts/0/id").asText())
        .isEqualTo(MemoryDbo.entryId("fact.md").toString());
    assertThat(context.at("/productKnowledge/facts/0/content").asText()).isEqualTo("Board fact.");
    final JsonNode reference = context.at("/productKnowledge/references/0");
    assertThat(reference).hasSize(2);
    assertThat(reference.required("id").asText()).matches("[0-9a-f-]{36}");
    assertThat(reference.required("summary").asText()).isEqualTo("Layout reference");
    assertThat(context.at("/lessons/references").isArray()).isTrue();
    assertThat(context.at("/lessons/references")).isEmpty();
    assertThat(context.at("/comments/0/author/type").asText()).isEqualTo("system");
    assertThat(context.at("/comments/0/author/id").asText()).isEqualTo("Scheduler");
    assertThat(context.at("/comments/0/content").asText()).isEqualTo(comment);
    assertThat(context.at("/comments/0/status").asText()).isEqualTo("TODO");
    assertThat(context.at("/comments/0/ticketSubState").isNull()).isTrue();
    assertThat(context.at("/interviewRounds/0/questions/0/answer").asText())
        .isEqualTo("Both\nviews");
    assertThat(context.at("/interviewRounds/1/questions/0/question").asText()).isEqualTo("Width?");
    assertThat(context.at("/interviewRounds/1/questions/1/answer").isNull()).isTrue();
    assertThat(context.at("/interviewRounds/1/ticketSubState").asText()).isEqualTo("DESIGNING");
    assertThat(context.path("designDocument").asText()).isEqualTo(design);
    assertThat(context.at("/attachments/0").asText()).startsWith(".canai/tickets/" + id)
        .endsWith("/" + file);
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    open();
    final JsonNode archived = yaml(later.render(PromptType.DESIGN, new PromptInput.Saved(id)));
    assertThat(archived.at("/attachments/0").asText())
        .startsWith(".canai/tickets_done/2026-11/" + id);
    assertThat(archived.path("designDocument").asText()).isEqualTo(design);
    assertThat(store.unresolvedMemories(memories)).hasSize(1)
        .anyMatch(problem -> problem.name().contains("missing.md"));
  }

  @Test
  @Tag("native-filesystem")
  void listsFilesOnceAndLinksFeedbackByOwnerWithoutCopyingPayloads() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    store.attachments().add(id, "User", "ticket.txt", "text/plain",
        new ByteArrayInputStream("payload-ticket".getBytes(UTF_8)));
    final TicketAttachmentUpload note = upload("comment");
    final UUID comment = store.comments().add(id, "User", "Please check", Optional.empty(),
        List.of(note)).id();
    final UUID goal = store.goals().add(id, 1, "User", "Opens").id();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(id, running.version(), "Which file?");
    final UUID question = store.input().transcript(id).getFirst().questions().getFirst().id();
    final TicketAttachmentUpload answer = upload("answer");
    final TicketInputDbo saved = store.input().saveAnswer(id, round.ticketVersion(), round.id(),
        new Answer(question, "Example", "User", List.of(answer)));
    store.input().resume(id, saved.ticketVersion(), round.id());
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    final TicketAttachmentUpload test = upload("test");
    store.testResponses().record(id, goal, 1, "User", TestResult.FAILED, "Check",
        List.of(test));
    open();
    assertThat(store.attachments().find(id, note.id()).orElseThrow().target())
        .contains(TicketAttachmentTarget.comment(comment));
    assertThat(store.attachments().find(id, answer.id()).orElseThrow().target())
        .contains(TicketAttachmentTarget.answer(question));
    assertThat(store.attachments().find(id, test.id()).orElseThrow().target())
        .contains(TicketAttachmentTarget.testResponse(goal, 1));
    prompts.templates().save(PromptType.IMPLEMENTATION_RESUME,
        "${fullTicket}\n${testResults}\nEND");
    final RenderedPrompt prompt = prompts.render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(id));
    assertThat(prompt.text()).doesNotContain("payload-").containsOnlyOnce("ticket.txt")
        .containsOnlyOnce("comment.txt").containsOnlyOnce("answer.txt")
        .containsOnlyOnce("test.txt");
    final JsonNode context = yaml(prompt);
    assertThat(context.at("/comments/0/attachmentIds/0").asText()).isEqualTo(note.id().toString());
    assertThat(context.at("/interviewRounds/0/questions/0/attachmentIds/0").asText())
        .isEqualTo(answer.id().toString());
    assertThat(context.at("/testResults/0/attachmentIds/0").asText())
        .isEqualTo(test.id().toString());
  }

  private static TicketAttachmentUpload upload(String name) {
    return new TicketAttachmentUpload(name + ".txt", "text/plain",
        () -> new ByteArrayInputStream(("payload-" + name).getBytes(UTF_8)));
  }

  @Test
  void calculatesCreationAndLastEditAgesAtPromptGeneration() throws IOException {
    final TicketDbo ticket = create();
    clock.advance(Duration.ofHours(70));
    store.comments().add(ticket.id(), "Editor", "Latest activity");
    clock.advance(Duration.ofHours(2));
    prompts = service(clock);
    prompts.templates().save(PromptType.DESIGN, "${ticket.createdAgo}|${ticket.lastEditedAgo}");
    assertThat(prompts.render(PromptType.DESIGN, new PromptInput.Saved(ticket.id())).text())
        .endsWith("3 days|2 hours");
  }

  @Test
  void retriesKeepTheSamePrefixThroughTheDesignAndFeedbackAsAgesChange() throws IOException {
    final TicketId id = create().id();
    store.design().saveDesign(id, "Reuse design");
    store.comments().add(id, "Editor", "Keep this feedback");
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final BoardPromptService later = service(Clock.offset(CLOCK, Duration.ofHours(2)));
    for (final PromptType type : List.of(PromptType.TICKET_REWRITE, PromptType.IMPLEMENTATION)) {
      final String first = prompts.render(type, input).text();
      final String retry = later.render(type, input).text();
      final String prefix = first.substring(0, first.indexOf("createdAgo:"));
      assertThat(prefix).contains("testableGoals:");
      if (type == PromptType.IMPLEMENTATION) {
        assertThat(prefix).contains("Reuse design", "Keep this feedback");
      }
      assertThat(retry).isNotEqualTo(first).startsWith(prefix);
    }
  }

  @Test
  @Tag("native-filesystem")
  void selectedScalarsReadOnlyTheRequestedTicketData() throws IOException {
    final TicketDbo ticket = create();
    at(active(ticket.id()).resolve("comments/broken/metadata.yml")).write("broken");
    prompts.templates().save(PromptType.DESIGN,
        "${ticket.priority} ${fullTicket.designEngine.model}");
    assertThat(prompts.render(PromptType.DESIGN, new PromptInput.Saved(ticket.id())).text())
        .endsWith("HIGH sample");
    assertThat(store.problems()).isNotEmpty();
  }

  @Test
  void workPromptsExposeAllHistoricalTestResultsAndCallerProgress() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final TicketTestableGoalDbo goal = store.goals().add(id, 1, "Petter", "Old text");
    final TicketDbo testing = store.tickets().saveTicket(
        ticket.toBuilder().status(TicketStatus.TEST).build());
    store.testResponses().record(id, goal.id(), 1, "Tester", TestResult.FAILED, "First feedback");
    store.goals().edit(id, goal.id(), 1, "New text");
    final TicketDbo todo = store.tickets().saveTicket(testing.toBuilder().status(TicketStatus.TODO)
        .build());
    store.tickets().saveTicket(todo.toBuilder().status(TicketStatus.TEST).build());
    store.testResponses().record(id, goal.id(), 2, "Tester", TestResult.PASSED, "Verified again");
    store.goals().delete(id, goal.id());
    prompts.templates().save(PromptType.IMPLEMENTATION_RESUME,
        "${testResults}\n${operation}\nactive: ${ticket.testableGoals}\nEND");
    final PromptWork work = PromptWork.builder().progress(Optional.of("Partly completed"))
        .targetRef(Optional.of("main")).conflicts(List.of("README")).build();
    final JsonNode context = yaml(prompts.render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(id, work)));
    assertThat(context.path("testResults")).hasSize(2);
    assertThat(context.at("/testResults/0/testedGoalText").asText()).isEqualTo("Old text");
    assertThat(context.at("/testResults/0/comment").asText()).isEqualTo("First feedback");
    assertThat(context.at("/testResults/1/result").asText()).isEqualTo("PASSED");
    assertThat(context.at("/operation/progress").asText()).isEqualTo("Partly completed");
    assertThat(context.at("/operation/conflicts/0").asText()).isEqualTo("README");
    assertThat(context.path("active")).isEmpty();
  }

  private static JsonNode yaml(RenderedPrompt rendered) throws IOException {
    final String text = rendered.text();
    final String schema = rendered.contract().description();
    final int start = text.indexOf(schema) + schema.length();
    return RepositoryYaml.builder().build().readTree(text.substring(start, text.indexOf("\nEND")));
  }
}
