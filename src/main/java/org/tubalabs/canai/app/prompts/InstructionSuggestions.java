package org.tubalabs.canai.app.prompts;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Service
@RequiredArgsConstructor
public class InstructionSuggestions {
  private final BoardMemoryManager knowledge;
  private final TextOnlyDesign design;
  private final ObjectMapper json;

  public PromptReply.Instructions suggest(BoardBaseDbo board, Draft draft) throws IOException {
    final Map<String, Object> context = new LinkedHashMap<>();
    context.put("editor", draft.editor());
    context.put("name", draft.name());
    if (draft.editor() == Editor.SKILL) {
      context.put("description", draft.description());
    } else if (!knowledge.forBoard(board).listCategories().contains(draft.name())) {
      throw new IllegalArgumentException("Unknown category.");
    }
    context.put("markdown", draft.markdown());
    context.put("request", draft.request());
    context.put("lessons", selected(board, draft.lessons()));
    return (PromptReply.Instructions) design.run(board, PromptType.INSTRUCTION_DRAFT,
        new PromptInput.Instructions(json.writeValueAsString(context)));
  }

  private List<Advice> selected(BoardBaseDbo board, Map<UUID, UUID> revisions) throws IOException {
    if (revisions.isEmpty() || knowledge.disabled(board)) {
      return List.of();
    }
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final List<Advice> selected = new ArrayList<>();
    for (final Map.Entry<UUID, UUID> entry : revisions.entrySet()) {
      final LessonDbo lesson = lessons.find(entry.getKey())
          .filter(item -> item.revision().equals(entry.getValue()))
          .orElseThrow(LessonChanged::new);
      selected.add(new Advice(lesson.summary(), lesson.content()));
    }
    return selected;
  }

  private record Advice(String summary, String content) {
  }

  public static final class LessonChanged extends IllegalStateException {
  }

  public enum Editor {
    CATEGORY, SKILL
  }

  public record Draft(Editor editor, String name, String description, String markdown,
                      String request, Map<UUID, UUID> lessons) {
    public Draft {
      lessons = lessons == null ? Map.of() : Map.copyOf(lessons);
      final boolean described = editor == Editor.SKILL && description != null
          && !description.isBlank();
      if (editor == null || name == null || markdown == null || request == null
          || !described && markdown.isBlank() && request.isBlank()) {
        throw new IllegalArgumentException("Describe the instructions or enter a draft.");
      }
    }
  }
}
