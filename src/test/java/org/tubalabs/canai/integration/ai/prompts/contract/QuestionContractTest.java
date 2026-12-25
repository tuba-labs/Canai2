package org.tubalabs.canai.integration.ai.prompts.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.board.ticket.input.InputQuestion;

class QuestionContractTest {
  private static final String TICKET = """
      {"outcome":"needs_input","questions":[%s],"progress":"Checked"}""";
  private static final String INTERVIEW = """
      {"answer":"Checking","questions":[%s]}""";
  private static PromptContracts contracts;
  private static ResponseContract ticket;
  private static ResponseContract interview;

  @BeforeAll
  static void loadContracts() throws IOException {
    contracts = new PromptContracts();
    ticket = contracts.forRequest(ReplyKind.DESIGN, List.of(), List.of());
    interview = contracts.forRequest(ReplyKind.INVESTIGATION_INTERVIEW, List.of(), List.of());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "\"Why?\"",
      """
      {"question":"Name?","type":"TEXT","options":["A"],"recommendation":"B"}""",
      """
      {"question":"Count?","type":"INTEGER","options":["1"],"recommendation":"-2"}""",
      """
      {"question":"Show?","type":"BOOLEAN","recommendation":"Yes"}""",
      """
      {"question":"Tint?","type":"RGB","recommendation":"#AabB01"}""",
      """
      {"question":"Day?","type":"DATE","recommendation":"2024-02-29"}""",
      """
      {"question":"Where?","type":"CHOICE","options":["A","B"],"recommendation":"B"}"""
  })
  void bindsTheSameQuestionInBothWorkflows(String item) {
    final PromptReply.Questions input = (PromptReply.Questions) ticket.validate(
        TICKET.formatted(item));
    final PromptReply.Interview assessment = (PromptReply.Interview) interview.validate(
        INTERVIEW.formatted(item));
    assertThat(input.questions()).hasSize(1).isEqualTo(assessment.questions());
    final InputQuestion question = input.questions().getFirst();
    if (!question.options().isEmpty() && question.type() != InputQuestion.Type.CHOICE) {
      assertThat(question.options()).doesNotContain(question.recommendation());
      question.validate("42", "");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "\"type\":\"TEXT\",\"recommendation\":\" \"",
      "\"type\":\"TEXT\",\"recommendation\":\"Use your best judgement.\"",
      "\"type\":\"INTEGER\",\"recommendation\":\"1.2\"",
      "\"type\":\"BOOLEAN\",\"recommendation\":\"true\"",
      "\"type\":\"RGB\",\"recommendation\":\"#123\"",
      "\"type\":\"DATE\",\"recommendation\":\"2026-13-01\"",
      "\"type\":\"CHOICE\",\"options\":[\"A\",\"Other\"],\"recommendation\":\"Other\"",
      "\"type\":\"CHOICE\",\"options\":[\"A\",\"A\"]",
      "\"type\":\"CHOICE\",\"options\":[\"A\"]",
      "\"type\":\"TEXT\",\"options\":[\"A\\nB\"]",
      "\"type\":\"INTEGER\",\"options\":[\"1.2\"]",
      "\"type\":\"DATE\",\"options\":[\"2026-01-01\"]",
      "\"type\":\"RGB\",\"options\":[\"#000000\"]",
      "\"type\":\"BOOLEAN\",\"options\":[\"Yes\"]"
  })
  void rejectsInvalidFieldsBeforeBinding(String fields) {
    final String item = "{\"question\":\"Value?\"," + fields + "}";
    rejects(ticket, TICKET.formatted(item), "REPLY_SCHEMA_INVALID");
    rejects(interview, INTERVIEW.formatted(item), "REPLY_SCHEMA_INVALID");
  }

  @Test
  void checksMembershipWhenBinding() {
    final String item = """
        {"question":"Where?","type":"CHOICE","options":["A","B"],"recommendation":"C"}""";
    rejects(ticket, TICKET.formatted(item), "REPLY_VALUE_INVALID");
    rejects(interview, INTERVIEW.formatted(item), "REPLY_VALUE_INVALID");
  }

  private static void rejects(ResponseContract contract, String reply, String code) {
    assertThatThrownBy(() -> contract.validate(reply))
        .isInstanceOfSatisfying(InvalidPromptReplyException.class,
            failure -> assertThat(failure.violation().code()).isEqualTo(code));
  }

  @Test
  void restoresOriginalRecommendationsForFixedSequentialAndGoalReplies() throws IOException {
    final Map<UUID, String> goals = Map.of(UUID.randomUUID(), "Check the export.");
    final ResponseContract fixed = SavedImplementation.prior("implementation-v17");
    final ResponseContract merge = new ResponseContract(ReplyKind.MERGE, "merge-v2",
        SavedImplementation.priorWorkflow("merge-v2").json());
    for (final ResponseContract saved : List.of(fixed, SavedImplementation.prior("sequential-v3"),
        GoalContract.build(ReplyKind.IMPLEMENTATION, fixed.definition(), goals),
        GoalContract.build(ReplyKind.MERGE, merge.definition(), goals))) {
      final ReplyKind kind = saved.version().startsWith("merge")
          ? ReplyKind.MERGE : ReplyKind.IMPLEMENTATION;
      for (final String format : List.of(saved.schema(), saved.description())) {
        final String prompt = "## Final reply (" + saved.version() + ")\n" + format + "\nData";
        final ResponseContract restored = contracts.forSavedWorkflow(kind, prompt);
        assertThat(restored.schema()).isEqualTo(saved.schema());
        final String items = """
            "Why?",{"question":"Name?","type":"TEXT","recommendation":" "}""";
        final PromptReply.Questions response = (PromptReply.Questions) restored.validate(
            TICKET.formatted(items));
        assertThat(response.questions()).containsExactly(new InputQuestion("Why?"),
            new InputQuestion("Name?"));
      }
    }
  }
}
