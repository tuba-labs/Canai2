package org.tubalabs.canai.http.ticket;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.input.TicketInputService;

record TicketInputForm(MultiValueMap<String, String> fields) {
  private static final String PREFIX = "answer.";

  void submit(TicketInputService service, TicketId ticket, long version, UUID round) {
    final Map<UUID, String> answers = new HashMap<>();
    fields.forEach((key, values) -> {
      if (key.startsWith(PREFIX)) {
        answers.put(TicketFields.uuid(key.substring(PREFIX.length())), single(values));
      }
    });
    if (fields.containsKey("answer")) {
      // A single-question form already open before the upgrade posts this field.
      if (!answers.isEmpty()) {
        throw new IllegalArgumentException("Ambiguous interview submission.");
      }
      service.answer(ticket, version, round, single(fields.get("answer")));
    } else {
      service.answer(ticket, version, round, answers);
    }
  }

  private static String single(List<String> values) {
    if (values.size() != 1) {
      throw new IllegalArgumentException("Duplicate answer for an interview question.");
    }
    return values.getFirst();
  }
}
