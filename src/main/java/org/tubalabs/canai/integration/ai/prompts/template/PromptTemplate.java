package org.tubalabs.canai.integration.ai.prompts.template;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Compiles trusted template text once. Inserted values are never parsed as template text. */
@Getter
@Accessors(fluent = true)
public final class PromptTemplate {
  public enum Origin {
    BUNDLED, APP, BOARD
  }

  private static final Pattern TOKEN = Pattern.compile("\\$\\$|\\$\\{([^}]*)(}|$)");
  private final PromptType type;
  private final Origin origin;
  private final String text;
  @Getter(lombok.AccessLevel.NONE)
  private final List<Token> tokens = new ArrayList<>();

  public PromptTemplate(PromptType type, Origin origin, String text) {
    this.type = type;
    this.origin = origin;
    this.text = Objects.requireNonNull(text);
    if (text.isBlank()) {
      throw new IllegalArgumentException(origin + " prompt " + type + " is empty.");
    }
    if (type.fragment() && text.replace("${warmedRepositoryContext}", "")
        .contains("## Final reply (")) {
      throw new IllegalArgumentException("Remove the final reply header. Canai supplies it.");
    }
    final Matcher matcher = TOKEN.matcher(text);
    while (matcher.find()) {
      final String name = matcher.group(1);
      if (type == PromptType.COMMON_INSTRUCTIONS
          && PromptVariables.COMMON_INSTRUCTIONS.equals(name)) {
        throw new IllegalArgumentException("Common instructions cannot include themselves. "
            + "Remove ${commonInstructions} or use $${commonInstructions} for literal text.");
      }
      if (name != null && (!"}".equals(matcher.group(2))
          || !PromptVariables.forType(type).contains(name))) {
        throw new IllegalArgumentException(origin + " prompt " + type
            + " has an invalid placeholder at character " + (matcher.start() + 1) + ": " + name);
      }
      if (("boardKnowledge".equals(name) || "productProposalCriteria".equals(name)
          || "knowledgeRemovals".equals(name)) && variables().contains(name)) {
        throw new IllegalArgumentException("Include " + name + " only once.");
      }
      tokens.add(new Token(matcher.start(), matcher.end(), name));
    }
  }

  public List<String> variables() {
    return tokens.stream().map(Token::name).filter(Objects::nonNull).distinct().toList();
  }

  /** Only Common instructions can include board knowledge. Keep escaped dollars intact. */
  public String includeBoardKnowledge(String knowledge) {
    for (final Token token : tokens) {
      if ("boardKnowledge".equals(token.name())) {
        final String suffix = text.substring(token.end());
        return text.substring(0, token.start()) + knowledge
            + (knowledge.isEmpty() ? suffix.replaceFirst("^\\R\\R", "") : suffix);
      }
    }
    return text;
  }

  /** Compose trusted templates before selecting context fields and placing the reply schema. */
  public PromptTemplate includeCommonInstructions(String instructions) {
    if (instructions.isBlank()) {
      return insertCommon("");
    }
    // Older consumers still own the context fields. Keep their positions and resume feedback.
    final PromptTemplate common = new PromptTemplate(PromptType.COMMON_INSTRUCTIONS, origin,
        instructions);
    final StringBuilder shared = new StringBuilder();
    int offset = 0;
    for (final Token token : common.tokens) {
      if (token.name() != null && variables().contains(token.name())) {
        final int line = instructions.lastIndexOf('\n', token.start()) + 1;
        final boolean branch = instructions.substring(line, token.start()).equals("testingBranch: `")
            && instructions.startsWith("`", token.end());
        shared.append(instructions, offset, branch ? line : token.start());
        offset = token.end() + (branch ? 1 : 0);
      }
    }
    shared.append(instructions, offset, instructions.length());
    return insertCommon(shared.toString().stripTrailing());
  }

  private PromptTemplate insertCommon(String shared) {
    final StringBuilder expanded = new StringBuilder();
    int at = 0;
    for (final Token token : tokens) {
      if (PromptVariables.COMMON_INSTRUCTIONS.equals(token.name())) {
        expanded.append(text, at, token.start());
        if (at == 0) {
          expanded.append(shared);
        }
        at = token.end();
      }
    }
    final String combined = expanded.append(text, at, text.length()).toString();
    if (combined.contains("## Final reply (") && !text.contains("## Final reply (")) {
      throw new IllegalArgumentException("Canai supplies the final reply header.");
    }
    return new PromptTemplate(type, origin, combined);
  }

  public String render(Map<String, String> values) {
    return render(values, "");
  }

  /** Insert the final reply format before the first line containing a variable. */
  public String render(Map<String, String> values, String format) {
    int inputs = -1;
    final StringBuilder result = new StringBuilder();
    int at = 0;
    for (final Token token : tokens) {
      result.append(text, at, token.start());
      if (token.name() == null) {
        result.append('$');
      } else if (!PromptVariables.WARMED.equals(token.name())) {
        if (inputs < 0) {
          inputs = result.lastIndexOf("\n") + 1;
        }
        final String value = Objects.requireNonNull(values.get(token.name()), token.name());
        final int line = text.lastIndexOf('\n', token.start() - 1) + 1;
        final String indent = text.substring(line, token.start());
        result.append(!indent.isEmpty() && indent.isBlank()
            ? value.replace("\n", "\n" + indent) : value);
      }
      at = token.end();
    }
    result.append(text, at, text.length());
    if (format.isEmpty()) {
      return result.toString();
    }
    if (inputs < 0) {
      return result.append("\n\n").append(format).toString();
    }
    return result.insert(inputs, format + "\n\n").toString();
  }

  private record Token(int start, int end, String name) {
  }
}
