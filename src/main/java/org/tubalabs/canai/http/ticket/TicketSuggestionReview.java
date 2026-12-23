package org.tubalabs.canai.http.ticket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.ProposalNumber;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionPlan;
import org.tubalabs.canai.board.ticket.TicketId;

/** Carry only checkbox choices across tabs. Read all proposal content from the same turn. */
record TicketSuggestionReview(InvestigationRoom room, String revision, Turn turn,
                              List<Integer> numbers, List<Selection> required,
                              Map<Integer, Options> options) {
  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
          DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
          DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  static TicketSuggestionReview from(InvestigationRoom room, String revision, Turn turn,
      TicketSuggestionSource source, BoardSettingsDbo defaults) {
    final int owner = source.proposal();
    final List<Integer> numbers = source.selected(turn.proposal(owner).dependsOn());
    try {
      final Map<Integer, Options> options = readOptions(source);
      for (int number = 1; number < owner; number++) {
        if (turn.rejected().contains(number)) {
          options.remove(number);
          continue;
        }
        options.putIfAbsent(number, new Options(number, defaults.markReadyByDefault(),
            defaults.skipDesignByDefault(), defaults.aiTestsByDefault(),
            turn.proposal(number).dependsOn(), turn.proposal(number).dependsOnTicketIds()));
      }
      final PromotionPlan plan = new PromotionPlan(turn, number -> {
        final Options choice = options.get(number);
        return PromotionPlan.suggested(turn, number, choice.ready(), choice.skipDesign(),
            choice.aiTests(), choice.dependsOn(), choice.dependsOnTicketIds());
      });
      return new TicketSuggestionReview(room, revision, turn, numbers,
          plan.prerequisites(owner, numbers), Map.copyOf(options));
    } catch (final JsonProcessingException | IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "Check the earlier proposals and their prerequisites.", e);
    }
  }

  private static Map<Integer, Options> readOptions(TicketSuggestionSource source)
      throws JsonProcessingException {
    final Map<Integer, Options> choices = new HashMap<>();
    if (source.reviewOptions() == null) {
      return choices;
    }
    final JsonNode parsed = JSON.readTree(source.reviewOptions());
    if (!parsed.isArray()) {
      throw new IllegalArgumentException("Missing proposal choices.");
    }
    for (final JsonNode node : parsed) {
      if (node instanceof ObjectNode fields && !fields.has("dependsOnTicketIds")) {
        fields.putArray("dependsOnTicketIds");
      }
      final Options option = JSON.treeToValue(node, Options.class);
      if (option == null || option.number() < 1 || option.number() >= source.proposal()
          || choices.put(option.number(), option) != null) {
        throw new IllegalArgumentException("Unknown or duplicate proposal.");
      }
    }
    return choices;
  }

  String encoded() throws JsonProcessingException {
    return JSON.writeValueAsString(options.values());
  }

  record Options(@JsonDeserialize(using = ProposalNumber.class) int number,
                 boolean ready, boolean skipDesign, boolean aiTests,
                 @JsonDeserialize(contentUsing = ProposalNumber.class) List<Integer> dependsOn,
                 List<TicketId> dependsOnTicketIds) {
    Options {
      dependsOn = List.copyOf(dependsOn);
      dependsOnTicketIds = List.copyOf(dependsOnTicketIds);
    }
  }
}
