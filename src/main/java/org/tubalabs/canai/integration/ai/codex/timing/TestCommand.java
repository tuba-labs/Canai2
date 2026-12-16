package org.tubalabs.canai.integration.ai.codex.timing;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Recognize explicit test invocations inside common PowerShell, cmd and Unix shell wrappers. */
final class TestCommand {
  private static final Pattern SEPARATOR = Pattern.compile(
      "[;&|\\r\\n]+|\\s(?:-command|-c|-lc|/c)\\s+", Pattern.CASE_INSENSITIVE);
  private static final Pattern EXTENSION = Pattern.compile("\\.(?:exe|cmd|bat|ps1)$");
  private static final Pattern GRADLE = Pattern.compile("(?:[\\w:-]+:)?(?:[\\w-]*test|check)");
  private static final Pattern SKIP =
      Pattern.compile("-d(?:maven\\.test\\.skip|skiptests)(?:=true)?");

  private TestCommand() {
  }

  static boolean matches(String command) {
    for (final String segment : SEPARATOR.split(command)) {
      final String clean = segment.replace("\"", "").replace("'", "").strip();
      if (!clean.isEmpty() && invocation(clean.toLowerCase(Locale.ROOT).split("\\s+"))) {
        return true;
      }
    }
    return false;
  }

  private static boolean invocation(String[] words) {
    final String path = words[0].replace('\\', '/');
    final String name = path.substring(path.lastIndexOf('/') + 1);
    final String tool = EXTENSION.matcher(name).replaceFirst("");
    final List<String> args = Arrays.asList(words).subList(1, words.length);
    return switch (tool) {
      case "pytest", "py.test", "jest", "vitest", "phpunit", "rspec", "ctest" -> true;
      case "mvn", "mvnw" -> args.stream().noneMatch(SKIP.asMatchPredicate())
          && (args.contains("test") || args.contains("verify")
              || args.contains("integration-test"));
      case "gradle", "gradlew" -> !args.contains("-x") && !args.contains("--exclude-task")
          && args.stream().anyMatch(GRADLE.asMatchPredicate());
      case "npm", "pnpm", "yarn", "bun", "npx" -> script(args);
      case "cargo", "go", "dotnet", "make" -> args.contains("test");
      case "node" -> args.contains("--test");
      case "uv" -> args.contains("run") && args.contains("pytest");
      default -> tool.matches("py(?:thon[\\d.]*)?") && args.contains("-m")
          && (args.contains("pytest") || args.contains("unittest"));
    };
  }

  private static boolean script(List<String> args) {
    if (args.isEmpty() || args.contains("install") || args.contains("add")) {
      return false;
    }
    return args.contains("test") || args.contains("jest") || args.contains("vitest")
        || args.stream().anyMatch(word -> word.startsWith("test:"));
  }
}
