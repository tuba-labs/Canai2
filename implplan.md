# Canai2 implementation plan

Build Canai2 on the contracts in `org.tubalabs.canai` and use the working behavior in
`../canai` as the reference. Canai2 starts with **fresh boards**. The migration inputs are
source code, resources and behavioral tests. Give the new installation its own state file,
board checkouts and logs. Memory selection for a ticket and review of proposed memory changes
after testing are **two distinct operations**. Accepted memories live in the source repository.

**During Processing, the user answers questions and Codex owns the work, including merging.**
The worker schedules those steps and recovers them after interruption. In `TEST`, the tester
has explicit **Pass** and **Fail** actions for the deployment on screen. The plan treats
marking a new ticket ready as part of intake.

Canai2 currently has a Java 21/Lombok build, Dbo records and service interfaces.
`MakeReadyAction` is its one concrete ticket action. The action manager is empty and the
prompt interfaces have no implementations. The wrapper, Checkstyle configuration, tests
and board guide referenced by `AGENTS.md` are in the donor.

The first milestone is a Spring Boot app that starts on Java 21 and whose Maven build checks
the project's Java style. [Spring Boot and code style](#1-set-up-spring-boot-and-code-style)

The first workflow milestone takes a ticket from creation through Mark ready to a saved design
using a fixture agent. Restarting the app must show the ticket, the exact prompt and the
design, and resume at Implementing.

The donor reviewed here is the working tree on branch `test`, based on `1a3b71d`. It contains
local changes, including the design step, its prompt and its response schema. Take each
feature and its tests from the same working-tree snapshot. [Board behavior and storage](../canai/Canai.md) · [Workflow design](../canai/BoardWorkflowDesign.md)

## How the parts fit

The repository runtime assembles one board's services, worker, write lock and read view.
An HTTP request resolves the board before loading a ticket. The worker uses those same
board-scoped services. Git, the agent CLI and remote repository access sit behind injected
contracts. Spring discovers extensions as lists. Bind extensions that need board storage
to the selected runtime so two boards can process tickets independently.

The board Git checkout holds ticket data, attachments, design checkpoints, prompt exchanges
and proposal decisions. The source repository holds accepted memories on its deploy branch
and code under development in ticket worktrees. Raw CLI streams, process leases and
credentials are local to the host. [Donor runtime assembly](../canai/src/main/java/local/canai/repository/RepoRuntime.java)

| Canai2 owner | Code to take from `../canai/src/main/java/local/canai` | Responsibility in the new app |
| --- | --- | --- |
| `TicketDbo`, `TicketService`, `IdGenerator` | `board/ticket/TicketStore`, creation and field checks in `TicketEdits` | Store the immutable ticket, including title and Markdown text. Add active create, find and list operations. Reserve the new generator's dated ID across active and archived tickets, retrying collisions. Create at revision 1. |
| `TicketCommentService`, `TicketAttachmentService`, `TicketMemoryCategoryService` | Comment receipts and attachment buckets in `TicketStore`, upload handling in `TicketEdits`, normalization in `MemoryNames` | Each edit returns the updated ticket and changed item. Keep ordered `TicketCommentDbo` entries with stable replay IDs. `TicketAttachmentDbo` holds metadata and a distinct file reference even for equal filenames. Category edits change the ticket's assignments. |
| `TicketAction`, `StatusRestrictedAction`, `TicketActionManager` | User action IDs and availability in `board/ticket/TicketActionManager` | These are backend commands. The page renders a button or form for each available action. On submission the handler receives typed input and rechecks the saved state. |
| Worker step handlers | `board/work/WorkActionManager`, `WorkAction`, `WorkStep`, `TicketQueue` | Register steps by their durable operation ID. The worker claims a ticket, runs its design, implementation or merge handler, then records the outcome. Board delivery operates on a batch of approved tickets. |
| `TicketRunningProgressDbo`, `TicketRunningDesignService` | `board/workflow/TicketWorkState`, `ProcessingStep`, `board/ticket/TicketDesign` | Persist the current substep and Markdown design by ticket ID. Record the resumable operation and reason for waiting. The design service owns the board copy and supplies the same text for the ticket worktree and implementation prompt. |
| `MemoryService`, `MemoryDbo`, `TicketMemoryService`, `MemorySuggestionService` | `board/learning/catalog`, `BoardMemory`, `MemoryReview`, `MemoryUpdates` | A catalog entry has an ID, categories, summary and body. The string passed to `connectTicketToMemory` is the memory ID. A link can outlive the entry. Extend the suggestion contract to retain the originating ticket, round, proposed operation, reviewed revision and decision. |
| `PromptGeneratorService`, `PromptGenerator`, `PromptType` | `infrastructure/PromptTemplate`, `board/workflow/TicketPrompts`, `board/ticket/TicketEditor`, `repository/BoardAdviceRuns` | Render the requested prompt from the ticket and its board context. |
| `TicketPromptService`, `TicketPromptRequestDbo`, `TicketPromptResponseDbo`, `EngineChoice` | `board/run/Runs`, `RunFiles`, `RunTelemetry`, `RunContinuation`, `agent/AgentHarness` and `agent/codex` | Persist each exchange by prompt ID. The runner owns invocation, raw output and recovery. The provider adapter translates model and effort, execution permissions and usage. |
| `TicketHistoryService` | Done records in `TicketStore`, transition events in `Ticket`, history reads in `repository/view` and `http/board` | Archive completed tickets and retain their design, exchanges and delivery references. Use the UTC date in each ticket ID for inclusive date-range pagination. Count and page matching IDs before loading the selected records. |

Copy leaf code first, including the template renderer, resource files, Git and agent
contracts and their fixtures. Use the donor's mutable `Ticket`, `BoardWorker` and
`RepoRuntime` to locate rules and move them to their owning services. Keep storage paths and
serialization inside those services. Use `Optional` for normal absence, including an
unwritten design or a history lookup that misses.

When an existing design choice makes an agreed workflow difficult to implement, ask the
project owner before changing that choice. Show the concrete use case, what the current
contract makes difficult and the smallest change that would address it.

### State the worker must be able to recover

- **Edit revision and work round.** Use `TicketDbo.version` as the optimistic revision.
  `saveTicket` compares the caller's revision under the board lock, increments on success and
  returns the stored record. Carry the implementation round separately in workflow state.
  Old `Ticket.version` identifies that round in prompts, commit subjects and retries. A comment
  changes the edit revision. Answering a design question starts a new round. Retrying a failed
  merge keeps the round and resumes the merge.
- **Stage and attention.** Use the four `TicketStatus` values `TODO`, `RUNNING`, `TEST` and `DONE`.
  Represent the donor's `NEEDS_INPUT` behavior with an attention reason, saved step and queued
  or waiting state attached to the owning stage. Processing feedback releases the worker.
  A post-pass failure belongs to the test workflow. The `DONE` substep of
  `TicketStatus.RUNNING.substate()` completes processing and hands off to `TEST`. Board-level `DONE`
  follows the manual verdict and memory decisions.
- **Work evidence.** Add focused Dbo records and services as each slice needs them. Preserve
  acceptance criteria, transition history, lease and retry, ticket branch, tested and deploy
  commits, board-wide test number, correction links and pending delivery. A ticket can be in
  history while its approved revision still awaits delivery.

### Optimistic locking

Add a `version` field where independent writes could overwrite each other. The caller sends
the revision it read, either on the Dbo or with the command. For a local board edit, compare
all expected revisions under the board write lock before changing any board files. Advance each
changed record's revision once in the same checkpoint. On a conflict, preserve the user's
draft. A worker reloads the current state and checks whether its operation still applies.
If a later slice adds a revision to an existing Canai2 file, read a missing revision as 1
and advance it on the next successful edit.

| Write | Revision to check |
| --- | --- |
| Edit a ticket, its comments, attachments or categories | Use `TicketDbo.version`. Answer also checks the displayed question's progress revision. Save the reply, uploaded files and queued step together so a stale tab cannot answer a newer question. |
| Claim or advance a worker step | Add `version` to `TicketRunningProgressDbo`. Record the active invocation ID and advance the revision when starting or superseding an attempt, including a retry in the same step and round. Check both before replacing the board design or advancing progress. |
| Decide a pending memory proposal | Give each independently editable proposal an ID and version. Check that the version the reviewer saw is still pending. Verify the reviewed file's Git blob ID or expected absence at that path. Publish only if the deploy ref still points to the commit just checked. If it moves, recheck the affected paths. |
| Complete a prompt exchange | Store the terminal response once per prompt ID. Replaying the same completion returns the saved receipt. A conflicting second completion preserves the first and reports the conflict. |

## Prompt generation and execution

Implement `PromptGeneratorService` with an injected `List<PromptGenerator>`, indexed by
`type()`. Its `generatePrompt(type, ticket)` delegates to the matching generator's
`generatePrompt(ticket)`. Reject duplicate registrations and report a missing generator by
prompt type. Test dispatch for each enabled type. Generators obtain the saved design,
selected memories, attachments and other required context from board-scoped reads.
Rendering returns text. The workflow owns checkpointing and the runner owns execution.
[PromptGeneratorService](src/main/java/org/tubalabs/canai/integration/ai/prompts/PromptGeneratorService.java) · [Donor prompt assembly](../canai/src/main/java/local/canai/board/workflow/TicketPrompts.java)

| Prompt type | Donor material | Inputs and result |
| --- | --- | --- |
| `TICKET_REWRITE` | `ticket-rewrite.md`, `rewrite-result.json`, `TicketEditor` | Render the submitted text and criteria with valid models, efforts and categories. Return suggestions for the editor to apply individually. |
| `MEMORY_CHOICE` | Candidate lookup in `MemoryCatalog` and formatting in `MemoryGuidance` | Add a selection template and schema. Present relevant IDs and summaries from one catalog revision. Validate returned IDs against those candidates and save the links through `TicketMemoryService`. An empty selection is valid. |
| `DESIGN` | `ticket-design.md`, `ticket-context.md`, `design-result.json` | Use the request, criteria, feedback, attachments and chosen memories. A valid result supplies Markdown or asks a question. |
| `IMPLEMENTATION` | `ticket-implementation.md`, revision and follow-up fragments, `implement-result.json` | Include the original request and saved design together, branch, prior response and correction context. Validate the outcome and reviewed file manifest. Save any memory proposals for later review. |
| `ADVICE` | `ticket-advice.md`, `attention-advice-result.json`, `BoardAdviceRuns` | Include the attention reason, failed operation and conversation. The worker can attach an explanation to its question. The user responds through Answer. |
| `MEMORY_REVIEW` (new) | `PostTestWork`, `MemoryReview`, write/forget shapes in `learn-result.json` | After Manual Pass, review the saved proposals against the catalog contents they would change. Give this operation its own generator and schema. Persist recommendations separately from the acceptance or rejection that authorizes a catalog change. |

The donor's current post-pass path processes saved proposals. Reuse that behavior for
decisions and replay when adding the separate review prompt. Draft rewrite, batch split
and category checks must also work before ticket creation. Give draft and board operations
their own inputs and receipt owner. Share the templates, validator and harness with ticket
runs. Merge resolution and verification repair likewise need their own operation context.
[Templates](../canai/src/main/resources/prompts) · [Response schemas](../canai/src/main/resources/schemas)

For a design run, put the following calls on the normal worker path.

1. Claim the ticket and capture its board, work round, step and catalog revision. Render
   `generatePrompt(DESIGN, ticket)`. Save the exact outgoing text and schema before launch.
   Use `TicketPromptService.savePromptRequest` to allocate a prompt ID and record the requested
   engine. Resolve the ticket override and board defaults at this boundary. The proposed
   mapping uses `EngineChoice.mode` for the donor model ID. Pass workspace permissions
   independently.
2. Run through `AgentHarness` outside the board write lock. Use the prompt ID as the
   invocation ID for raw events, the final message and any session continuation. Give each
   new attempt its own ID. The adapter reports operational failures through `AgentException`.
   Reuse `Contracts` to validate against the schema sent,
   including the ticket ID, workflow round, phase and outcome.
3. Complete the exchange once under its prompt ID. Extend `TicketPromptService` to record launch
   failures and their messages (`addResponse` currently has no success argument), and to
   represent a request waiting for a response. Keep CLI success distinct from JSON validation.
   Preserve the reported engine and input, cached input and output tokens. Reuse the donor's
   `long` token counts and optional breakdown. Use the empty `TokenUse` as an immutable
   usage record on the response so that unavailable counts and zero usage stay distinguishable.
4. Recheck the claimed progress version, invocation ID, round and step under the lock.
   Save a question with its attention state, or checkpoint the validated design and advance
   to Implementing. On restart, establish ownership and use the validated reply for the
   recorded active invocation. A superseded reply is retained in the run history.

## Implementation order

### 1. Set up Spring Boot and code style

1. **Build and launch.** Copy `mvnw`, `mvnw.cmd` and `.mvn/wrapper/maven-wrapper.properties`.
   Adapt Canai2's POM using its own Maven coordinates and the donor's Java 21, Spring Boot
   web with Jetty, executable JAR plugin and Lombok annotation processor settings. Replace
   the sample `org.tubalabs.Main` with a minimal `@SpringBootApplication` in
   `org.tubalabs.canai`. [Donor POM](../canai/pom.xml)
2. **Share the Java style.** Copy `config/checkstyle/google_checks.xml` and the donor's
   Checkstyle plugin configuration. Bind `check` to Maven's `verify` phase for main and test
   Java sources. Copy IntelliJ's `Project.xml` and `codeStyleConfig.xml` under
   `.idea/codeStyles/` so Reformat Code and Optimize Imports use the project scheme. Apply
   it to the existing scaffold and fix the initial findings. Use two-space indents,
   four-space continuations, a 100-column margin and sorted explicit imports with statics
   first. [Checkstyle rules](../canai/config/checkstyle/google_checks.xml) · [IntelliJ project scheme](../canai/.idea/codeStyles/Project.xml) · [Scheme selection](../canai/.idea/codeStyles/codeStyleConfig.xml)
3. **Prove the setup.** Add the Boot test starter, ArchUnit and the donor's Surefire
   `manual-integration` profile. Point `ProductionClasses` at the new boot class and run the
   `ArchitectureTest` rule for Spring field injection. Add a startup smoke test that boots
   Jetty on an ephemeral port with no board configuration.

**Done when** `.\mvnw.cmd test` passes the startup and architecture tests,
`.\mvnw.cmd checkstyle:check` passes on the existing sources, and `.\mvnw.cmd verify`
produces an executable JAR.

### 2. Boot one isolated board

Add YAML support for the first board configuration. Port the `Git` contract, atomic file
writes from `Disk`, local checkpoints from `BoardGit` and per-board construction from
`Repositories` and `RepoRuntime`. Bring in Thymeleaf, Markdown and JSON Schema with their
first callers.

**Check.** Start with an empty registration list, then load one local fixture board. Extend
`ArchitectureTest` as packages arrive. Only `http` owns MVC, board services are independent
of repository wiring, and the CLI adapter is independent of tickets.

### 3. Create, edit and mark a ticket ready

Implement the file-backed ticket and history services. One workable fresh layout uses
`tickets/<id>/` for active records, `history/<UTC-date>/<id>/` for archived records and
`designs/<id>.md` for board designs. Keep status in the Dbo. Use ticket-relative file
references so moving a ticket to history preserves downloads. Translate optionals at the
YAML boundary and take defensive copies of record collections.

Adapt `TicketEdits` and `TicketDrafts` one action at a time. Start with create, load,
comment, upload, category assignment and Mark ready through a small board-scoped controller.

**The web page collects input. A backend action executes one completed submission.**

1. On `GET /r/<board-id>/tickets/<id>`, the backend loads the ticket and its current
   workflow state. `TicketActionManager` lists the stable IDs of available user actions.
   The ticket view includes those IDs, the displayed revision and any pending question or
   test handoff. The page renders the corresponding controls.
2. The browser posts the action ID, displayed revision and form values to the donor's
   board-scoped `/r/<board-id>/api/edits` route. The controller binds each action's input to a typed
   submission and turns uploaded files into staged references. A `TicketAction<S>` receives
   the loaded ticket and its submission `S`. [Donor edit controller](../canai/src/main/java/local/canai/http/board/ticket/TicketEditController.java)
3. Under the board write lock, the backend checks the expected revisions and calls
   `isAvailable` against current state before executing. Save the command's effects in one
   checkpoint, then return the edit receipt so the page can refresh. On a stale submission,
   return HTTP 409 with the saved draft. The worker picks up queued work in a separate step.

| User action | What the page sends | What the backend does |
| --- | --- | --- |
| Mark ready | A button posts the ticket ID and revision immediately. | Check the ticket is unready and in `TODO`. Set `ready(true)` with `toBuilder()` and return the Dbo from `saveTicket` with its new revision. |
| Answer | Display the pending Codex question. Collect the reply and optional files, then submit them with the displayed ticket and progress revisions. | Check that the question is still current. Save the answer and attachments, queue the step and return. The worker resumes from that checkpoint. |
| Pass or Fail | Show the deployment under test. Send the displayed round, branch, handoff number and deployed commit with the verdict. Fail includes feedback. | Check the deployment is still awaiting a verdict. Pass queues post-test work. Fail records feedback and creates a linked correction. |

Narrow the existing `MakeReadyAction` to TODO intake and use the stored result as shown
above. Codex asks for input by checkpointing a question and releasing the worker. A later
page load or refresh displays that question and Answer arrives in its own request.
[MakeReadyAction](src/main/java/org/tubalabs/canai/board/ticket/actions/todo/MakeReadyAction.java) · [Donor ticket view](../canai/src/main/resources/templates/board/ticket/detail.html)

Index the injected action handlers by stable ID and reject duplicate IDs. Carry the
`Response.dbo()` from each edit into the next in a composite command. At startup, recover
the last complete checkpoint, preserve any partial writes and replay pending edits by ID.

**Check.** Create, reload and mark ready through HTTP. Two different edits based on one revision
produce one successful write and one `TicketOptimisticLockingException`. Check retry of a
comment, two uploads with the same name, removal into the deleted bucket and a date-range
history page crossing a UTC day boundary.

### 4. Select memories and complete the first design

Read accepted memories from `canai/memorycategories/` on the source deploy branch. Map the
relative path, category tags, description and Markdown body to `MemoryDbo` in the
`MemoryService` adapter. Provide a catalog read pinned to a deploy commit so selection and
rendering use the same evidence. Keep pending suggestions and selected IDs with the board
ticket.
Implement catalog reads and per-ticket memory links. Reuse `MemoryNames` for canonical
categories and `MemoryGuidance` for rendering. Include assigned categories that have no
memories yet and supply a stable order when rendering sets. Wire `MEMORY_CHOICE` and
`DESIGN` through `PromptGeneratorService`, `TicketPromptService` and the fixture harness.
Assemble the worker step dispatcher from an injected list as in `WorkActionManager`. Use
`TicketQueue`, `Ownership` and `TicketWorktrees` to claim a ready ticket and open its
worktree. Port `TicketDesignWork` and the file checks from `TicketDesign`. Save the
validated Markdown on the board and at `canai/<ticket-id>-design.md` in the worktree.
Preserve a conflicting worktree design for feedback.

**Check.** A design question lets a second ready ticket start. Close and reopen the first
ticket's page, answer its saved question with attachments and verify the worker resumes it
once. Submit from a tab showing a superseded question and verify the reply and uploads stay
in the draft.
Restart after the design checkpoint and verify that implementation receives the original
request and saved design. Port `PromptTemplateTest`, `TicketPromptsTest` and the relevant
`ContractsTest` cases. Add selection cases for unknown, duplicate and subsequently deleted IDs.

### 5. Implement, recover and deploy for manual testing

Port the queue rules from `TicketQueue`, leases from `Ownership`, result reuse from
`TicketResponse` and the working Codex adapter behind `AgentHarness`. Persist the claim
before launching work. Recover active work first, then pending finalization, test work,
answered feedback and ready TODOs. Within TODO use Emergency, High, Medium and Low, then
creation time and ID. In `TicketPriority`, Medium corresponds to the donor's Normal default
and Low to Backlog. Skip parked `RUNNING` tickets until answered and check for a surviving
child before issuing a new claim. Permit one ticket runner per board while independent
editor calls use their own receipts.

Adapt `CodeGit`, `ImplementationVerification`, `TicketMergeWork`,
`MergeResolutionAgent` and `LifecycleHooks` to the worker steps. Start a ticket branch from
the board's deploy revision, verify the manifest and publish the reviewed commit. Codex owns
the merge onto the current deploy branch, including conflict resolution. Give it the
expected revisions and worktree. Verify the reported paths and resulting Git ancestry
before publishing and checkpointing. The worker resumes transient failures at the saved
step. When a decision needs a person, it asks a question and releases the slot. Answer queues
that same merge. Record the tested and deployed commits and the board's next handoff number
before moving to `TEST`.

**Check.** A surviving child keeps its lease and a recovered valid reply is applied once.
Start a second invocation for the same step and round, then deliver the first reply late.
Only the second invocation can advance progress or replace the saved design.
An unlisted file stays in the worktree for review. A conflict resolves through the worker,
including a case that needs one Answer. A failed hook resumes from its saved step. Use
the donor's `FixtureCodex` and temporary repositories.

### 6. Record a verdict, review memories and deliver

Port the verdict rules in `TicketEdits`, proposal handling in `PostTestWork` and release
behavior in `BoardRelease`. Check the submitted round, branch, test number and deployed
commit under the board lock. Fail records feedback and creates one linked ready correction
in a single board commit. The parent waits in `TEST`. Pass queues the separate
`MEMORY_REVIEW` operation when proposals exist. An empty set completes the review immediately.
The worker applies the
board's approval settings.
When a write, replacement or forget proposal requires a person, show the proposed change
and record their Answer through `MemorySuggestionService`. Require fresh review if the
destination changed. Publish accepted edits together on the source deploy branch and record
the candidate commit before pushing. On restart check whether the branch contains it, then
finish the board checkpoint. Keep the memory commit distinct from the code revision the tester saw.

Archive the passing ticket and its resolved correction chain together. Once blockers clear,
the worker drives the final merge through Codex according to the board's merge or
merge-and-push policy. Track the approved revision until it reaches the delivery branch.
Reuse release blockers, ancestry checks, branch cleanup and hook receipts from `BoardRelease`.
Check recorded revisions before repeating a Git operation or resuming a failed hook.

**Check.** Fail a parent, pass its correction and retrieve both from history. Cover an empty
proposal set, a rejected change and a changed memory awaiting fresh approval. Race a proposal
edit against approval of its previous version and verify the stale approval cannot publish it.
A restart between a successful publication and its board checkpoint recovers the same revision.

### 7. Finish the user and operator paths

| Feature | Code to port and completion check |
| --- | --- |
| Repository setup and isolation | Adapt `RepoSetup`, `DeployKeys`, `BoardPublisher` and `repository/remote`. Inspect and connect separate source and board repositories, persist registration after a successful board push and start one worker per registration. Exercise two boards with independent paths, keys, defaults and workers. |
| Board, editor and history | Port `http` controllers, `repository/view`, Thymeleaf templates and matching static assets together. Preserve `/r/<board-id>/`, first-board routes, filters, sorting, historical pagination and conditional refresh. Test the toolbar and POST handlers against the new rules. Active Processing is read-only, waiting Processing offers Answer, and an outstanding test verdict offers Pass and Fail. Port free-form and use-case creation, acceptance criteria, rewrite, category suggestions, batch preview and atomic create. Replay an accepted batch after closing the browser. |
| Runs and background work | Port raw exchanges, resumable event streaming, usage and pricing, advice, background task views and Problems. Exercise two attempts for one ticket, a failed call and an editor run made before ticket creation. Retain the draft trace when attaching it to created tickets. |
| Maintenance and operations | Adapt `BoardBackup`, `BoardMaintenance`, `BoardJanitor` and its discovered tasks. Reconcile the view from local checkpoints and push a completed snapshot outside the write lock. Port structured agent review of committed repository instructions, memory freshness, quota and tool discovery, board settings and appearance, and deployment/restart scripts with their consumers. Verify that a blocking instruction verdict pauses new work and that a backup warning permits processing to continue. |

## Verification and handoff

Use the donor's behavior tests with the new public entry points. Unit tests use fixtures for
Git, GitHub, agents and remote services. Run these commands in Canai2 after the build slice.

```powershell
.\mvnw.cmd test
.\mvnw.cmd '-Dtest=ArchitectureTest' test
.\mvnw.cmd checkstyle:check
```

Run the affected manual integration method after porting its slice. For example, the
design and recovery path has a concrete test in the donor.

```powershell
.\mvnw.cmd -Pmanual-integration '-Dtest=WorkflowIT#designFeedbackReleasesTheWorkerAndTheDesignFollowsTheTicket' test
```

| Change under test | Further targeted donor method |
| --- | --- |
| Recovery after a lost run receipt | `WorkflowIT#lostExitReceiptReusesRawResponseAndFinalizationIsIdempotent` |
| Worker-owned conflict resolution | `WorkflowIT#automaticallyResolvesTheDeployConflictWithoutRerunningImplementation` |
| Approval and delivery, triggered by the worker | `WorkflowIT#allTicketsStartOnDeployAndOnlyTheApprovedBoardSnapshotCanMerge` |
| Accepted memories published together | `BoardMemoryIT#writesOneCatalogCommitWithACompleteReplacementAndDeletionInAnIsolatedWorktree` |
| Ticket run history in the UI | `PagesIT#eachTicketAttemptShowsItsOwnPromptAndFinalResponse` |
| Per-board isolation | `RepositorySetupIT#registersTwoBoardsThroughTheUIAndKeepsRequestsAndWorkersIsolated` |
| External deployment runner | `PowerShellDeploymentIT#powershellOwnsTheBuildAndRestartAfterTheBoardHookQueuesTheBranch` |

The release exercise is a fresh registration followed by create, design, implementation,
shared deployment, human verdict, memory decision, delivery and history lookup. Repeat with
a design question, a failed manual test and a restart during a run. Record the passing
method or the specific blocker in each implementation ticket.
