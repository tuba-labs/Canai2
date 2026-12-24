Reduce test runtime without weakening coverage. The first four classes below accounted for 39m 01s of a 50m 53s verification on [CA-261223-SDLD7K](https://tubalabs.servegame.com/r/canai/tickets/CA-261223-SDLD7K). The engine and both controllers already mocked Git. Verification ended with two errors, and a passing focused retry overwrote some per-method timings.

## Scope and workflow

- Reconcile the inventory at `718f1025` against the testing skill. Account for every case across 231 automated Java classes, 19 manual integration classes and 31 JavaScript files, including devlog. Identify which tests need changes and why, and explain why the others can stay as they are.
- Work in the order below, one changed Java class or JavaScript test file per subtask, with a separate substantive commit for each. Java paths start at `src/test/java/org/tubalabs/canai/`. Leave compliant cases alone. Avoid empty or cosmetic commits.
- Replace incidental disk, Git, process, HTTP, Spring and clock setup with the shared fakes or focused fixtures. Use controlled completions and observable events instead of unnecessary waits. Exercise real application logic.
- Preserve necessary filesystem, Git, browser, concurrency, failure and restart coverage. Keep genuine large-scale integration checks available. Preserve each unique regression assertion. Remove a duplicate only with evidence of equivalent coverage.
- Keep automated Java suites offline and token-free. Preserve suite selection, verification and existing hang safeguards.

## Coverage in the four slowest classes

- `BoardTicketEngineTest` (22m 06s): Exercise the [six unusable merge evidence variants](repo:src/test/java/org/tubalabs/canai/app/ticket/execution/BoardTicketEngineTest.java#L3246-L3285) directly where possible. Retain representative persisted workflows, including recovery, and automated [resume and correction coverage](repo:src/test/java/org/tubalabs/canai/app/ticket/execution/BoardTicketEngineTest.java#L447-L483) for more than 100 sequential items in one batch.
- `InvestigationControllerTest` (7m 58s) and `TicketRegistrationControllerTest` (3m 04s): Move repeated rule checks below MockMvc where equivalent. Keep actual request handling and rendered results covered for both controllers.
- `CreationLedgerTest` (5m 53s): The [1,000-ticket check](repo:src/test/java/org/tubalabs/canai/board/investigation/CreationLedgerTest.java#L294-L319) alone took 337.3s. Keep all 40 batches automated in memory. Use a small automated on-disk order crossing the 25-item boundary to verify cross-batch persistence and references, restart recovery and safe retry after a lost acknowledgement. Retain an explicit way to run the full on-disk scale check.

## Verification and timing

- Run focused checks per subtask and combined verification once. Include affected Node and browser checks. Follow `AGENTS.md` for targeted manual integration.
- Compare available before-and-after case and suite timings from required runs. Flag missing or incomparable data.
- Treat five seconds per automated case and roughly ten seconds for the unit suite as advisory. Add no enforced timeout or performance gate.