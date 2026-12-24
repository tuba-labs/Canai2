Teach contributors to choose the smallest test that can detect the bug. Add `.agents/skills/testing/SKILL.md` with clear triggers for writing, reviewing and speeding up tests. Link it from `AGENTS.md` without changing verification rules.

Adapt and cite these sources for Canai’s Java 21, Spring Boot 3.5, Maven, Node and browser setup:

- [GitHub Desktop’s testing skill](https://github.com/desktop/desktop/blob/development/.github/skills/testing/SKILL.md): isolated fixtures and simulated remotes.
- GitHub Awesome Copilot’s [java-junit](https://github.com/github/awesome-copilot/blob/main/skills/java-junit/SKILL.md): deterministic tests and meaningful assertions.
- GitHub Awesome Copilot’s [spring-boot-testing](https://github.com/github/awesome-copilot/blob/main/skills/spring-boot-testing/SKILL.md): choosing between plain Java, focused controller tests and full application tests.
- Anthropic’s [webapp-testing](https://github.com/anthropics/skills/blob/main/skills/webapp-testing/SKILL.md): verifying observable browser behavior.

In the skill:

- Show working examples using actual fixture names and APIs for Git and board synchronization, ticket versions and batch receipts, clocks, task and agent completions, and HTTP failures. Exercise production decisions with the fakes. Use controlled time and observable events instead of sleeps.
- Explain when plain Java or in-memory fakes suffice and when real integration checks are necessary. Cover small temporary-file round trips, interrupted writes followed by reopening to verify recovery, opt-in Git history checks, focused MockMvc tests and browser reconnect without duplicate submission. Separate lightweight scale checks from explicitly selected disk-scale tests.
- Map focused unit tests, tagged automated integrations, manual `*IT` checks and JavaScript/browser tests to their verification commands. Keep automated suites offline and token-free.
- Explain how to inventory cases, preserve unique assertions and establish equivalent coverage before removing duplicates.
- Follow `shared/test-timings.md` for `report_test_timings` when available on required runs. Review individual and cumulative execution time. Treat five seconds per automated case and roughly ten seconds for the unit suite as advisory. Add no timeout or performance gate.