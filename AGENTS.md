# Canai engineering guide

For all UI changes, use the ui-design skill.

## Design and packages

- Give each class one clear responsibility. Keep persistence, validation,
  workflow, and presentation in focused classes. Keep control flow direct
  and split long methods at meaningful steps. Use roughly 70 lines as a cue
  to review whether a class has distinct responsibilities.
- Group code by feature and mirror the packages in tests. Around ten types in
  a package is a cue to look for cohesive features with narrow public APIs.
- Keep internals package-private where practical. Put types shared across
  classes in their own files. Nest types when they belong to a single owner,
  such as an enum of its states.
- Use domain terms and explicit local types. Use constructors for ordinary
  creation and named factories for parsing, validation, or implementation
  selection. Keep static helpers pure and close to the feature that uses them.
- Keep changes scoped to the ticket and follow existing entry points and
  transaction boundaries.
- Use Lombok to remove routine code while keeping the class contract visible.
- If that is persisted to disc use Dbo pattern from the existing source (clean record + service)
- When creating mutated variants of immutable objects use lomboks toBuilder and mutate only the expected field.

## Dependencies and extension points

- Inject Spring dependencies and configuration through constructors. Depend on
  contracts at boundaries such as Git, agent CLIs, and remote services.
  Reuse the contracts the project already provides.
- Let Spring discover beans and inject them as lists where applicable. See Janitor.
- Keep controllers and MVC types in `http`. The repository runtime assembles
  board services. Keep board services independent of repository wiring.
- Use code for workflow invariants and schema validation. Use the agent's
  structured review to assess repository instruction conflicts and decide
  whether processing should pause.

## Java contracts

- Declare local variables `final` when Java allows it. Leave method and
  constructor parameters unqualified by `final`.
- Return `Optional` for normal absence and empty collections for empty results.
  Unwrap optionals at serialization and framework boundaries and honor
  the existing YAML and JSON contracts.
- Use an exception type that describes the failure. Type should inform if fault 
  is transient or requires manual action. Use feature-specific types where
  callers need to recover, retry, or map the failure to a status.
- Catch failures where the code can handle them and preserve the cause when
  translating exceptions. Agent adapters expose operational failures through
  `AgentException`.

## Formatting

- Use the Google-derived rules in `config/checkstyle/google_checks.xml`.
- Use one top-level type per Java file, two-space indents, four-space 
  continuations, a 100-column formatting margin,  and braces for multiline
  control statements.
- Use explicit imports. Group static imports first and sort each group
  alphabetically. In IntelliJ, use Reformat Code and Optimize Imports.
- Run `./mvnw checkstyle:check` for a style check. Maven also runs it during
  `verify`.

## Verification

- Run `./mvnw test` (`.\mvnw.cmd test` on Windows) for code changes. Aim for
  roughly ten seconds of test execution. Use fixtures and test doubles for
  Git, GitHub, coding agents, remote HTTP services, and other external
  processes. Unit tests run offline and consume zero agent tokens.
- The unit suite includes `ArchitectureTest`. It checks the production
  dependency boundaries and flags Spring field injection. Run it by itself
  with `./mvnw -Dtest=ArchitectureTest test`.
- Tests named `*IT.java` run through the `manual-integration` profile.
  When a change affects behavior covered by one of these tests, run the
  relevant method with `./mvnw -Pmanual-integration '-Dtest=ClassIT#method' test`.
  For example, `WorkflowIT` covers workflow and branches, `PagesIT` covers HTTP,
  `RepositorySetupIT` covers setup, and `PowerShellDeploymentIT` covers external restarts.
- Reserve the full manual integration profile for an explicit request.
  Report the targeted checks you ran, or the reason a relevant check could
  not run, in the ticket handoff.
