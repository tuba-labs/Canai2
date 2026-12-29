package org.tubalabs.canai.integration.ai.codex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

public final class FixtureCodex {
  private FixtureCodex() {
  }

  public static Path javaExecutable() {
    final String executable = System.getProperty("os.name").startsWith("Windows")
        ? "java.exe" : "java";
    return Path.of(System.getProperty("java.home"), "bin", executable);
  }

  public static ProcessBuilder command(String mode, Path response) {
    final URI location = URI.create(FixtureCodex.class.getProtectionDomain().getCodeSource()
        .getLocation().toString());
    return new ProcessBuilder(javaExecutable().toString(), "-cp", Path.of(location).toString(),
        FixtureCodex.class.getName(), mode, response.toString());
  }

  public static void main(String[] args) throws IOException, InterruptedException {
    final String mode = args[0];
    if (mode.equals("arguments")) {
      Files.writeString(Path.of("inherited"), System.getenv("FIXTURE_VALUE"));
      Files.write(Path.of(args[1]), java.util.Arrays.asList(args).subList(2, args.length));
      return;
    }
    if (mode.startsWith("job-")) {
      JobFixture.run(mode, Path.of(args[1]));
      return;
    }
    if (mode.startsWith("server")) {
      new FixtureServer(Path.of(args[1])).run(mode);
      return;
    }
    if (mode.equals("quota") || mode.equals("quota-only")) {
      accountQuota(mode.equals("quota"));
      return;
    }
    if (mode.equals("child")) {
      Thread.sleep(Duration.ofSeconds(30));
      return;
    }
    final Path response = Path.of(args[1]);
    final String prompt = new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
    System.out.println("{\"type\":\"thread.started\"}");
    System.err.println("fixture diagnostic");
    switch (mode) {
      case "failure" -> System.exit(23);
      case "cancel" -> waitForChild(response.getParent());
      case "complete" -> respond(response, prompt);
      default -> throw new IllegalArgumentException(mode);
    }
  }

  private static void accountQuota(boolean withAccount) throws IOException {
    final BufferedReader in = new BufferedReader(new InputStreamReader(System.in,
        StandardCharsets.UTF_8));
    if (!in.readLine().contains("\"method\":\"initialize\"")) {
      throw new IOException("Expected initialization");
    }
    System.out.println("{\"id\":1,\"result\":{}}");
    if (!in.readLine().contains("\"method\":\"initialized\"")
        || !in.readLine().contains("\"method\":\"account/rateLimits/read\"")) {
      throw new IOException("Expected a rate-limit request");
    }
    System.out.println("{\"method\":\"account/updated\",\"params\":{}}");
    System.out.println("""
        {"id":2,"result":{"rateLimits":{"primary":{"usedPercent":1}},"rateLimitsByLimitId":{\
        "codex":{"planType":"plus","primary":{"usedPercent":27,"windowDurationMins":300},\
        "secondary":{"usedPercent":100,"windowDurationMins":10080,"resetsAt":1800000000}}}}}
        """);
    if (!in.readLine().contains("\"method\":\"account/read\"")) {
      throw new IOException("Expected an account request");
    }
    if (withAccount) {
      System.out.println("""
          {"id":3,"result":{"account":{"type":"chatgpt","planType":"prolite",\
          "email":"alex@example.org"},"userId":"private-id"}}
          """);
    } else {
      System.out.println("{\"id\":3,\"error\":{\"code\":-32601,\"message\":\"Unavailable\"}}");
    }
  }

  private static void respond(Path response, String prompt)
      throws IOException, InterruptedException {
    System.out.println("""
        {"type":"item.started","item":{"type":"command_execution","id":"a","command":"mvn test"}}
        """);
    System.out.println("""
        {"type":"item.completed","item":{"type":"agent_message","text":"{\\"progress\\":55}"}}""");
    System.out.println("""
        {"type":"item.completed","item":{"type":"agent_message",\
        "text":"{\\"progress\\":35,\\"message\\":\\"Checking goals\\"}"}}""");
    final Path release = response.resolveSibling("release");
    final long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
    while (!Files.exists(release)) {
      if (System.nanoTime() >= deadline) {
        throw new IllegalStateException("Fixture was never released");
      }
      Thread.sleep(10);
    }
    System.out.println("""
        {"type":"item.completed","item":{"type":"command_execution","id":"a","exit_code":1}}
        """);
    Files.writeString(response, "Reply to " + prompt);
    System.out.println(
        "{\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":9,"
            + "\"cached_input_tokens\":4,\"output_tokens\":2}}");
  }

  static void waitForChild(Path directory) throws IOException, InterruptedException {
    final Process child = command("child", directory)
        .redirectInput(ProcessBuilder.Redirect.INHERIT)
        .start();
    try {
      Files.writeString(directory.resolve("pids"),
          ProcessHandle.current().pid() + "\n" + child.pid() + "\nready");
      child.waitFor();
    } finally {
      child.destroyForcibly();
    }
  }
}
