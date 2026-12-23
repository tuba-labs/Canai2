package org.tubalabs.canai.board.prompts.context;

import static org.tubalabs.canai.board.prompts.context.PromptYaml.NODES;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;

@RequiredArgsConstructor
final class TicketPromptHistory {
  private final TicketGitRepoStorage store;
  private final TicketId id;
  private final Instant now;
  private Map<TicketAttachmentTarget, List<UUID>> attachments;

  private void includeFiles(ObjectNode row, TicketAttachmentTarget owner) {
    if (attachments == null) {
      attachments = new HashMap<>();
      for (final TicketAttachmentDbo file : store.attachments().list(id)) {
        file.target().ifPresent(target -> attachments.computeIfAbsent(target,
            ignored -> new ArrayList<>()).add(file.id()));
      }
    }
    final List<UUID> ids = attachments.getOrDefault(owner, List.of());
    if (!ids.isEmpty()) {
      ids.stream().sorted().forEach(file -> row.withArray("attachmentIds").add(file.toString()));
    }
  }

  ArrayNode comments() {
    final ArrayNode rows = NODES.arrayNode();
    for (final TicketCommentDbo comment : store.comments().list(id)) {
      final ObjectNode row = rows.addObject();
      final ObjectNode author = row.putObject("author").put("id", comment.userId());
      comment.authorType().ifPresent(type -> author.put("type",
          type.name().toLowerCase(Locale.ROOT)));
      row.put("status", comment.status().name())
          .put("ticketSubState", comment.substate().map(TicketSubState::name).orElse(null))
          .put("content", comment.content())
          .put("createdAgo", PromptYaml.age(comment.created(), now));
      includeFiles(row, TicketAttachmentTarget.comment(comment.id()));
    }
    return rows;
  }

  ArrayNode interviews() {
    final ArrayNode rows = NODES.arrayNode();
    for (final TicketInputService.Round round : store.input().transcript(id)) {
      if (round.header().step().filter(TicketStatus.RUNNING.substate().CODE_HEALTH::equals)
          .isPresent()) {
        continue;
      }
      final ArrayNode questions = rows.addObject().put("sequence", round.header().sequence())
          .put("status", TicketStatus.RUNNING.name())
          .put("ticketSubState", round.header().step().map(TicketSubState::name).orElse(null))
          .putArray("questions");
      for (final TicketInputQuestionDbo question : round.questions()) {
        final ObjectNode row = questions.addObject().put("question", question.question())
            .put("type", question.type().name())
            .put("answer", question.answer().orElse(null));
        includeFiles(row, TicketAttachmentTarget.answer(question.id()));
        question.recommendation().ifPresent(value -> row.put("recommendation", value));
        question.comment().ifPresent(comment -> row.put("comment", comment));
        question.optionText().ifPresent(options -> options.lines().forEach(
            row.withArray("options")::add));
      }
    }
    return rows;
  }

  ArrayNode testResults(List<TicketTestableGoalDbo> goals) {
    final ArrayNode rows = NODES.arrayNode();
    for (final TicketTestableGoalTestDbo response : store.testResponses().history(id,
        goals.stream().map(TicketTestableGoalDbo::id).toList())) {
      final ObjectNode row = rows.addObject().put("goalId", response.goalId().toString())
          .put("responseVersion", response.responseVersion()).put("result", response.result().name())
          .put("testedGoalText", response.testedGoalText())
          .put("testedBy", response.testedByUserId())
          .put("testedAt", response.created().toString()).put("comment", response.comment());
      includeFiles(row, TicketAttachmentTarget.testResponse(response.goalId(),
          response.responseVersion()));
    }
    return rows;
  }
}
