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
- Persist every one-to-many relationship independently. Each child has a repository
  and a stable typed parent key. Load and compose related records explicitly, using
  bulk reads when needed. Parent DBOs contain no child collections, lazy loaders or
  cascading writes.

## Repository ticket storage

- Use `CanaiDirectory.NAME` for `.canai`. Board data lives in the source checkout.
  `BoardTicketManager.forBoard` supplies the repositories and locks for that board.
- Keep active tickets in `.canai/tickets/{id}`. Completing a ticket moves its whole
  directory to `.canai/tickets_done/{completion-yyyy-MM}/{id}`. Reopening moves it
  back. Reserve the full UTC-dated `TicketIdGenerator` candidate across both locations
  while creating the ticket. Retry collisions. The six-character suffix is for display.
- Store core metadata in `ticket.yml` and description in `description.md`. Create
  child directories on demand under `attachments`, `comments`, `prompts`, `categories`,
  `memories` and `testableGoals`. Use stable YAML fields and canonical status names.
  Store free-form text in adjacent UTF-8 files. Each ticket's `.gitattributes`
  preserves exact content and upload bytes across Git line-ending conversions.
- Resolve attachments by ticket and attachment ID. Memory associations refer to the
  catalog filename or category name. Their directory UUID derives from the full
  ticket ID, the type of link and that catalog identifier.
  Missing targets stay linked and are reported in Problems.
- Core edits check and advance `TicketDbo.version`, starting at one. Child writes
  leave it alone. All operations on a ticket share its lock with archive and reopen.
  Comments capture their creation state. Entering `TEST` advances `responseVersion`
  once. Only that open iteration accepts human test edits. Each goal response at
  `testableGoals/{goal}/responses/{version}` includes its tested text and comment.
  Archive goals with history. AI verification evidence belongs in a separate record.
- Save the exact credential-free prompt before invocation. Each retry gets a new
  exchange UUID. Its optional, write-once response records the harness outcome and
  only supplied telemetry. A context Git revision can identify referenced memory
  files. Keep raw events, environment and authentication data out of ticket history.
  The harness run directory owns verbose execution logs.
- Listings cache core headers by file identity, size and modification time. After
  an external checkout, merge or manual repair, call `BoardTicketManager.refresh(board)`
  to rebuild the locations, invalidate headers, reload the memory catalog and clear
  old storage Problems.
- Interrupted writes block only their ticket. Inspect the Git-ignored
  `.canai/.ticket-work/{id}` alongside the live files. Before `plan.yml` is published,
  changes are staged only. The plan names the source, destination, writes and removals.
  `old/` holds replaced files and any published removals. `new/` holds pending files.
  `committed` marks completed publication. Preserve a copy, finish or reverse the
  recorded changes and directory move, then move the reviewed journal aside and refresh.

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
