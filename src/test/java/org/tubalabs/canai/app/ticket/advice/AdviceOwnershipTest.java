package org.tubalabs.canai.app.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessThread;

class AdviceOwnershipTest extends AdviceFixture {
  @Test
  void anImportedWorkflowSessionCannotForkAnotherTicketsThread() throws IOException {
    final AdviceTopic first = questions(Optional.of(original.toString())).getFirst();
    final UUID replacement = UUID.randomUUID();
    final AdviceTopic copied = questions(Optional.of(replacement.toString())).getFirst();
    final UUID exchange = store.input().current(copied.ticket()).orElseThrow()
        .originatingExchange().orElseThrow();
    final Path response = active(copied.ticket()).resolve("prompts").resolve(exchange.toString())
        .resolve("response.yml");
    Files.writeString(response, Files.readString(response)
        .replace(replacement.toString(), original.toString()));
    open();
    ask(copied);
    assertThat(sent.getFirst().thread()).isEmpty();
    assertThat(sent.getFirst().choice()).isEqualTo(ENGINE);
    ask(first);
    assertThat(sent.getLast().thread()).contains(new HarnessThread(original, true));
  }

  @Test
  void anEditedQuestionDoesNotInheritTheOriginalConversation() throws IOException {
    final AdviceTopic topic = questions(Optional.of(original.toString())).getFirst();
    final Path question = active(topic.ticket()).resolve("input")
        .resolve(topic.reference().toString()).resolve("questions")
        .resolve(topic.question().orElseThrow().toString()).resolve("question.md");
    Files.writeString(question, "What about scoring?");
    open();
    ask(topic);
    assertThat(sent.getFirst().thread()).isEmpty();
    assertThat(sent.getFirst().prompt()).contains("What about scoring?")
        .doesNotContain("Which map?");
  }

  @Test
  void editedAdviceHistoryCannotResumeWorkflowOrOtherQuestions() throws IOException {
    final List<AdviceTopic> topics = questions(Optional.of(original.toString()));
    final Conversation first = ask(topics.getFirst());
    final UUID other = ask(topics.getLast()).lastAnswer().orElseThrow().thread().orElseThrow();
    Conversation chat = first;
    for (final UUID forged : List.of(other, original)) {
      final Conversation.Turn turn = chat.latest().orElseThrow();
      final Path metadata = checkout.resolve(".canai/advice").resolve(chat.header().id().toString())
          .resolve("messages").resolve(turn.message().id().toString()).resolve("attempts")
          .resolve(turn.attempt().id().toString()).resolve("metadata.yml");
      Files.writeString(metadata, Files.readString(metadata).replace(
          turn.attempt().thread().orElseThrow().toString(), forged.toString()));
      chat = advice.ask(board, topics.getFirst(), Optional.of(chat.revision()), "More?",
          updates::add);
      assertThat(sent.getLast().thread()).isEmpty();
      assertThat(sent.getLast().prompt()).contains("Which map?");
    }
  }

  @Test
  void aProviderReturningAnotherAdviceThreadCannotJoinTheTopics() throws IOException {
    final List<AdviceTopic> topics = questions(Optional.of(original.toString()));
    final Conversation first = ask(topics.getFirst());
    final UUID thread = first.lastAnswer().orElseThrow().thread().orElseThrow();
    doReturn(result(ANSWER, thread)).when(codex).start(any());
    assertThatThrownBy(() -> ask(topics.getLast())).isInstanceOf(AgentException.class);
    assertThat(advice.history(board, topics.getLast()).orElseThrow().lastAnswer()).isEmpty();
    assertThat(advice.history(board, topics.getFirst())).contains(first);
  }
}
