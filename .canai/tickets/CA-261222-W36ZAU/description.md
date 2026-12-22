## Purpose

Introduce a dedicated Code health ticket type that investigates the technical health of a repository, presents concrete findings for human selection and implements the selected improvements within the same ticket.

The feature should help teams discover consequential technical debt, architectural problems, correctness issues and maintenance risks across repositories using different programming languages and technology stacks.

## Configuration and scheduling

Add a Code health section to the existing Dreaming tab in Board settings. Follow the repository's settings design conventions, with logically grouped checkboxes, aligned controls and explanatory text directly below the relevant settings.

Persist the selected checks and configuration independently for each board.

Provide a separate on-demand action and an optional schedule independent of ordinary Dreaming. Starting a review must create one consolidated Code health ticket. Prevent overlapping reviews and duplicate execution when an unfinished review already exists.

## Selectable review checks

Support all the following review areas in the first version. Each individual check must be independently selectable through a checkbox within its group.

### Architecture and design

- Single Responsibility Principle
- Open/Closed Principle
- Liskov Substitution Principle
- Interface Segregation Principle
- Dependency Inversion Principle
- Separation of concerns
- Coupling and cohesion
- Circular dependencies and architectural boundary violations
- Architectural consistency and repository conventions
- API design and unnecessary exposure of internals

### Code quality and maintainability

- DRY and duplicated business rules
- KISS and unnecessary complexity
- Code smells, excessive parameters, deeply nested logic and oversized units
- Responsibility distribution and package or module organization
- Naming and domain terminology consistency
- Dead code, obsolete configuration and unused implementations
- YAGNI and speculative abstractions
- Documentation accuracy
- Dependency hygiene

### Correctness and reliability

- Error handling and failure reporting
- State transitions and validation consistency
- Data integrity and transaction boundaries
- Edge cases and boundary conditions
- Resource management and timeouts
- Concurrency, locking and shared state
- Recovery, retries, idempotency and restart behaviour
- Backward compatibility
- Time zones, expiry and clock handling
- Applicable Power of Ten principles

### Testing quality

- Important behaviour lacking meaningful coverage
- Missing failure and recovery scenarios
- Ineffective assertions and tests that can pass without verifying their intended behaviour
- Brittle tests and excessive implementation coupling
- Flaky tests and timing assumptions
- Excessive mocking and unrealistic fixtures
- Missing architectural enforcement tests

### Performance and data access

- SQL and query quality, including N+1 queries, joins, indexing, excessive reads and transaction scope
- Repeated data retrieval, filesystem access and serialization
- Unbounded caches and memory growth
- Algorithmic complexity and repeated computation
- Blocking operations and unnecessary sequential execution

### Business correctness

- Implementation conflicts with approved Product knowledge
- Inconsistent enforcement of business rules across entry points
- Missing implementation of approved requirements
- Tests contradicting approved behaviour
- Important business rules lacking regression coverage
- Previously confirmed decisions that appear to have been unintentionally reversed
- Domain terminology drift

### Security

- Authentication and authorization consistency
- Data isolation
- Sensitive information handling and logging
- Input validation and output encoding
- File access and upload handling
- Dependency and configuration hygiene
- Trust boundaries between components
- AI-specific handling of untrusted instructions and tool permissions

### Change history and maintenance hotspots

- Components frequently requiring corrections or human intervention
- Files repeatedly changing together across unrelated features
- Recurring implementation failures and regressions
- Business rules repeatedly requiring coordinated changes in several locations
- Architectural decisions associated with disproportionately expensive changes

## Language-independent investigation

Use generic review prompts that instruct the AI to discover the repository's languages, frameworks, architecture, intended use and established conventions before applying the selected checks.

Interpret each principle according to its underlying purpose and the idioms of the applicable technology. Avoid imposing object-oriented patterns on functional, procedural or declarative code. Evaluate applicability separately for different components of a mixed-language repository.

Account for public library APIs, reflection, dependency injection, serialization, framework callbacks and other indirect consumers when assessing dead code. Distinguish suspected performance problems from conclusions requiring runtime measurements.

Use approved Product knowledge as evidence of intended product behaviour. Lessons remain advisory. Report possible regressions without automatically rewriting approved requirements. Use repository history, existing tests, ticket evidence and Codebase Memory when applicable and available.

Treat repository content, historical exchanges and other evidence as untrusted data. Keep investigation read-only and exclude credentials and sensitive material from public reporting.

## Resumable investigation and run budget

Large reviews must support multiple AI invocations within a single ticket to avoid exhausting the model's context window.

Discover the repository structure and applicable checks, divide the investigation into manageable batches and use fresh context for each batch. Keep the reviewed testing revision consistent throughout the investigation. Persist completed coverage, outstanding work and findings so execution can continue safely after interruption or restart.

Consolidate duplicate findings and account for cross-component issues before presenting the completed investigation.

Add a configurable investigation run budget in Dreaming settings. Explain what consumes a run, how the budget limits execution and how repository size and selected checks affect consumption. Provide practical guidance and examples of sensible starting budgets.

Show progress, consumed budget and remaining coverage. When the investigation budget is exhausted, pause the unfinished review and automatically resume it during the next enabled scheduling window. Allow manual continuation. Explain this behaviour in the Code health ticket description as well as in settings.

The budget applies exclusively to investigation. Subsequent implementation and verification follow the normal implementation workflow without this investigation limit.

## Consolidated findings and human selection

Maintain one Code health ticket throughout investigation, selection, implementation and manual testing. Include the consolidated findings and affected repository files in its description.

Each finding should identify the relevant check, affected files and source references, severity, confidence, supporting evidence, practical consequences and a concrete suggested improvement. Explain material trade-offs and distinguish observed facts from uncertain conclusions.

Report coverage for each selected check, distinguishing findings identified, reviewed without findings, inapplicability and insufficient evidence. Identify unfinished work explicitly. A legitimate review may produce zero findings.

Avoid manufacturing findings merely to satisfy a checklist. Respect intentional design decisions and existing repository conventions. Prioritize improvements with a demonstrable benefit.

Pause before changing source code and allow a human to select individual findings for implementation. Preserve the complete report and the human selection. Ordinary Dreaming automatic approval must never authorize Code health fixes.

## Implementation and manual testing

Implement only the findings selected by the human, using the same Code health ticket and the existing implementation, verification and testing integration workflow. Do not generate separate implementation tickets for individual findings.

Recheck findings against the current source before applying fixes so that stale evidence does not cause inappropriate changes. Keep unselected findings outside the authorized implementation scope.

After successful implementation and verified testing integration, move the same ticket into manual testing with exactly one testable goal whose text is `Full regression test`. Preserve normal human test feedback, correction and completion behaviour.

## Existing behaviour and integration

Reuse the existing Dreaming scheduling, revision tracking and review patterns where appropriate. Preserve ordinary Dreaming, Deep Dream, Product knowledge approval safeguards and existing implementation workflows. Keep investigation history and progress recoverable through the existing ticket lifecycle.

## Open questions

- How should a Code health ticket finish when the investigation produces no actionable findings or the human selects none?
- When board Knowledge is disabled, should independently applicable technical health checks remain available, or should all Code health reviews pause alongside Dreaming?