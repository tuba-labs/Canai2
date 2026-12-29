package org.tubalabs.canai.integration.ai.codex.windows;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class WindowsCommand {
  private WindowsCommand() {
  }

  static char[] line(List<String> arguments) throws IOException {
    final String line = arguments.stream().map(WindowsCommand::quote)
        .collect(Collectors.joining(" "));
    if (line.indexOf('\0') >= 0 || line.length() >= 32767) {
      throw new IOException("Invalid Windows command line for Codex.");
    }
    return Native.toCharArray(line);
  }

  // Double backslashes before a closing or escaped quote for Windows argv decoding.
  private static String quote(String argument) {
    final StringBuilder result = new StringBuilder("\"");
    int slashes = 0;
    for (int index = 0; index < argument.length(); index++) {
      final char current = argument.charAt(index);
      if (current == '"') {
        result.append("\\".repeat(slashes + 1));
      }
      result.append(current);
      slashes = current == '\\' ? slashes + 1 : 0;
    }
    return result.append("\\".repeat(slashes)).append('"').toString();
  }

  static Memory environment(Map<String, String> variables) {
    final String block = variables.entrySet().stream()
        .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
        .map(entry -> entry.getKey() + "=" + entry.getValue())
        .collect(Collectors.joining("\0", "", "\0"));
    final Memory data = new Memory((long) (block.length() + 1) * Native.WCHAR_SIZE);
    data.write(0, Native.toCharArray(block), 0, block.length() + 1);
    return data;
  }
}
