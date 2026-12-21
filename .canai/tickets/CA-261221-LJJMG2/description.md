Make Board settings easier to navigate and configure, reflecting that Canai is designed to run as a single instance.

## Navigation and layout

Replace the separate settings navigation buttons with six consistent tabs.

- **General** — Local repository path, Git branches, Codex MCP and Product knowledge.
- **Board defaults** — Ticket defaults, Board layout and Suggested engines.
- **Publishing & notifications** — Existing publishing and notification configuration.
- **Prompt templates** — Existing board prompt editor and override management.
- **Stage hooks** — Existing hook configuration.
- **Caching** — Cache lifetimes and one shared setting for infrequent status checks.

Preserve existing URLs, independent save operations, validation feedback and direct links into settings. Keep the selected tab visible after saving or encountering an error.

Use the repository's UI design skill. Match the ticket editor's current 1200px maximum page width, centering and responsive gutters across all Board settings tabs. Keep aligned two-column settings rows, compact controls, subtle section separators and descriptions beneath their controls.

## Settings filter

Add an IntelliJ-style filter field above the settings content. Search across tabs using setting labels, section headings and explanatory text. Indicate which tabs contain matches and make matching settings easy to locate. Support clearing the filter and an empty-result state. Filtering must preserve entered values and must never submit a form. Search configuration descriptions without indexing entered values, credentials or prompt contents.

## Recovery timeout

Keep Recovery timeout exclusively in App settings, alongside the other scheduling controls. Remove the board override from the editor and effective settings resolution. Preserve the existing five-minute application default and apply the application value consistently to interrupted ticket recovery and dependency-related lease checks.

## Simplified caching

Retain the five existing configurable cache lifetimes for the entire ticket cache, Product knowledge, Lessons, Knowledge reviews and Investigations. Preserve their one-hour defaults and clearly display seconds beside each numeric control. Retain positive whole-number validation and clearing a field to restore its default.

Remove the separate Board refresh intervals section and its individual controls for active tickets, archived tickets, board overview, dependencies, manual test hooks, Codex MCP status and stale-data warnings.

Introduce one shared **Background status checks** setting under Caching, defaulting to 3600 seconds, for infrequent passive inspections such as Codex MCP configuration and manual test hook coverage. Explain which checks it governs. Explicit status checks must still obtain fresh results immediately. Newly recorded hook successes and relevant configuration changes should invalidate affected cached results promptly.

Canai already publishes ticket changes to its display cache when writes commit and explicitly refreshes after managed Git updates. Use the entire ticket cache lifetime as the periodic safeguard for external changes to both active and archived tickets. Eliminate redundant frequent filesystem scans. Archived tickets can still receive comments and be reopened, so retain immediate updates for those operations.

Preserve initial archive loading, timely recovery from failed cache updates and meaningful stale-data warnings. Keep browser polling at five seconds and maintain responsive board overview, dependency status and worker activity using internal refresh policies. The shared hourly setting must not delay workflow decisions, quota checks, actual hook execution or manual operations.

Read existing saved settings compatibly, preserving retained cache lifetime values and unrelated preferences. Retired interval fields and board recovery overrides must no longer influence behavior. Update relevant configuration documentation and automated tests.

## Scope for review

The shared background status setting is proposed as a per-board setting alongside the retained cache lifetimes. Its scope covers passive, infrequent status inspections. Broader changes to App settings navigation, prompt behavior, hook commands and execution scheduling are excluded.