package org.tubalabs.canai.app.codebase;

import java.util.List;

public record GraphQuery(String mode, String symbol) {
  public static final List<String> MODES =
      List.of("status", "symbols", "callers", "dependencies", "affected");

  public GraphQuery {
    if (!MODES.contains(mode) || symbol == null || symbol.length() > 200
        || !mode.equals("status") && !symbol.matches("[\\p{L}\\p{N}_.$:/@#-]+")) {
      throw new IllegalArgumentException("Use a symbol name or its qualified name.");
    }
  }

  String statement() {
    final String match = switch (mode) {
      case "callers" -> "(a)-[r:CALLS]->(b)";
      case "dependencies", "affected" -> "(a)-[r]->(b)";
      default -> throw new IllegalArgumentException("Expected a relationship.");
    };
    final String node = mode.equals("dependencies") ? "a" : "b";
    return "MATCH " + match + " WHERE " + node + ".name = '" + symbol + "' OR "
        + node + ".qualified_name = '" + symbol + "' RETURN a.qualified_name,type(r),"
        + "b.qualified_name,a.file_path,a.start_line,b.file_path,b.start_line LIMIT 30";
  }
}
