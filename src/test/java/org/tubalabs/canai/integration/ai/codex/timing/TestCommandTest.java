package org.tubalabs.canai.integration.ai.codex.timing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestCommandTest {
  @ParameterizedTest
  @ValueSource(strings = {
      "\"C:\\Program Files\\PowerShell\\7\\pwsh.exe\" -Command \".\\mvnw.cmd -o test\"",
      "cmd.exe /c mvnw.cmd -Pmanual-integration -Dtest=WorkflowIT#method test",
      "/bin/bash -lc './mvnw clean verify'",
      "mvn -q test", "./gradlew :app:test", "gradle integrationTest", "npm run test:unit",
      "npx playwright test", "pnpm test", "yarn jest", "cargo test", "dotnet test",
      "cd project && go test ./...", "python3 -m pytest", "pytest -q", "npx vitest run",
      "pwsh -Command \"Set-Location src; & '.\\mvnw.cmd' '-Dtest=Check' test\""
  })
  void recognizesTestRunners(String command) {
    assertThat(TestCommand.matches(command)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "", "git fetch origin test", "rg test src", "echo 'mvn test'", "type test.log",
      "git checkout test", "./mvnw -Dtest=Sample help:effective-pom", "./mvnw checkstyle:check",
      "mvn -DskipTests verify", "npm install jest", "npm run build", "cat pytest.ini",
      "git status; echo pytest", "gradle build -x test"
  })
  void ignoresReferencesToTestsAndSkippedTests(String command) {
    assertThat(TestCommand.matches(command)).isFalse();
  }
}
