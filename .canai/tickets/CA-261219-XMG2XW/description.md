## Objective

Help users manage long investigations by showing how much of the model's context window is occupied after each answer and allowing them to compact the active conversation without losing visible history.

## Context usage

Display a compact footer beneath every completed investigation answer, for example `Context 84,200 / 258,400 tokens · 33% used`.

Capture and persist the context measurement associated with each answer. Historical answers retain their original measurements across subsequent turns, compaction and page reloads.

Use the following presentation thresholds as proposed defaults:

- Below 70% — subtle, neutral indicator.
- From 70% to below 90% — amber indicator.
- At least 90% — prominent warning suggesting compaction.

Provide an accessible explanation that context can include instructions, conversation history, repository content and tool results. Keep the footer compact and usable on narrow screens.

## Manual compaction

Offer a single **Compact context** button alongside the latest context indicator when the investigation is active, idle and the selected engine supports native compaction.

Use Codex's native `thread/compact/start` operation on the existing investigation thread. Show progress using the existing investigation progress presentation. Prevent concurrent questions, ticket generation and duplicate compaction requests while compaction is running.

Wait for the engine to report completion before marking the operation successful. Insert a persistent, visually distinct event in the conversation, such as `Context compacted · 82% → 19%`, using before and after measurements when available. If the engine does not immediately supply a fresh measurement, report completion without inventing a result or presenting the previous measurement as current.

Preserve the complete visible conversation, attachments, historical exchanges, repository references and ticket proposal history. Subsequent questions and ticket generation must continue from the compacted investigation context.

Report failures clearly and restore the available investigation actions when the operation ends. Preserve existing history and avoid recording unsuccessful operations as successful compactions.

## Technical considerations

The existing CodexTurnUsage calculates token consumption across model calls within a turn. Those counters are unsuitable for determining context occupancy. Introduce separate optional context telemetry through the harness result, investigation persistence and presentation layers. Preserve existing token accounting and compatibility with older investigations.

Verify the semantics and availability of context occupancy, effective window capacity and post-compaction telemetry in the supported Codex App Server version. Distinguish estimates from authoritative measurements. When reliable data is unavailable, display an unavailable state without fabricating percentages or assuming a model-specific capacity.

Extend the harness contract with optional native compaction support, keeping Codex-specific protocol handling inside the adapter. Integrate with the existing investigation execution lifecycle, session ownership, progress reporting and concurrency controls. Keep investigation execution read-only with respect to the source repository.

## Scope exclusions

Leave automatic compaction policy to the engine. Do not introduce Canai-managed automatic thresholds, custom compaction instructions, editable summaries, fresh-session creation, target compression percentages or message retention controls in this iteration.

## Verification

Use synthetic Codex protocol fixtures and test doubles for automated coverage. Verify persisted investigation compatibility, presentation and operation lifecycle without consuming agent tokens. Run the relevant unit, architecture, style and targeted investigation integration checks.