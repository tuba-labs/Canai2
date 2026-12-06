package org.tubalabs.canai.board.hooks;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Parses the command line first, then expands values within individual arguments. */
public final class HookCommand {
  private static final Pattern ARGUMENT = Pattern.compile("(?:[^\\s\"]+|\"[^\"]*\")+");
  private static final String BATCH_ARGUMENTS = "CANAI_STAGE_HOOK_ARGUMENTS";
  private static final String BATCH_SCRIPT = """
      $values = [Text.Encoding]::UTF8.GetString(
          [Convert]::FromBase64String($env:CANAI_STAGE_HOOK_ARGUMENTS)).Split([char]0)
      Remove-Item Env:CANAI_STAGE_HOOK_ARGUMENTS
      $program = $values[0]
      $parameters = @($values | Select-Object -Skip 1)
      & $program @parameters
      exit $LASTEXITCODE
      """;
  private final List<String> arguments;
  private final List<String> variables;

  public HookCommand(String command) {
    if (command.isBlank() || command.codePoints().anyMatch(HookCommand::lineBreak)) {
      throw new IllegalArgumentException("Enter a single-line command.");
    }
    arguments = parse(command);
    if (arguments.getFirst().isBlank() || arguments.getFirst().contains("${")) {
      throw new IllegalArgumentException("Enter the executable path before any placeholders.");
    }
    variables = arguments.stream().filter(argument -> argument.contains("$"))
        .flatMap(argument -> template(argument).variables().stream()).distinct().toList();
    if (!PromptVariables.forCommand().containsAll(variables)) {
      throw new IllegalArgumentException("Use only single-value placeholders in hook commands.");
    }
  }

  public List<String> variables() {
    return variables;
  }

  public ProcessBuilder process(Map<String, String> values) {
    final List<String> expanded = arguments.stream()
        .map(arg -> arg.contains("$") ? template(arg).render(values) : arg).toList();
    if (expanded.stream().anyMatch(arg -> arg.codePoints().anyMatch(HookCommand::lineBreak))) {
      throw new IllegalArgumentException("A hook value contains a line break.");
    }
    final String executable = expanded.getFirst().toLowerCase(Locale.ROOT);
    if (File.separatorChar == '\\' && (executable.endsWith(".bat") || executable.endsWith(".cmd"))) {
      return batch(expanded);
    }
    return new ProcessBuilder(expanded);
  }

  private static List<String> parse(String command) {
    final List<String> result = new ArrayList<>();
    final Matcher matcher = ARGUMENT.matcher(command);
    int offset = 0;
    while (matcher.find()) {
      if (!command.substring(offset, matcher.start()).isBlank()) {
        throw new IllegalArgumentException("Use balanced double quotes around command arguments.");
      }
      result.add(matcher.group().replace("\"", ""));
      offset = matcher.end();
    }
    if (result.isEmpty() || !command.substring(offset).isBlank()) {
      throw new IllegalArgumentException("Use balanced double quotes around command arguments.");
    }
    return List.copyOf(result);
  }

  private static ProcessBuilder batch(List<String> arguments) {
    if (arguments.stream().anyMatch(arg -> arg.chars()
        .anyMatch(ch -> "%!\"&|<>^".indexOf(ch) >= 0))) {
      throw new IllegalArgumentException("A batch command or argument contains shell characters.");
    }
    final String encoded = Base64.getEncoder().encodeToString(
        BATCH_SCRIPT.getBytes(StandardCharsets.UTF_16LE));
    final ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoProfile",
        "-NonInteractive",
        "-EncodedCommand", encoded);
    builder.environment().put(BATCH_ARGUMENTS, Base64.getEncoder().encodeToString(
        String.join("\0", arguments).getBytes(StandardCharsets.UTF_8)));
    return builder;
  }

  private static boolean lineBreak(int character) {
    return character == '\n' || character == '\r' || character == 0;
  }

  private static PromptTemplate template(String value) {
    return new PromptTemplate(PromptType.DESIGN, Origin.BOARD, value);
  }
}
