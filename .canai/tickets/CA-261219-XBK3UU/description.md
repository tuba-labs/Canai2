Make MCP configuration and actual tool usage visible from the board so users can identify missing installations, discover available capabilities and understand whether agents use them successfully.

## Existing behaviour

Board settings already provides Codex MCP installation and status checks against the saved remote testing branch. The installation service reports CURRENT, MISSING or ATTENTION. Managed Codex runs receive MCP access independently at launch. AGENTS.md contains guidance and does not establish the connection.

The MCP server currently registers twelve tools across knowledge, tickets and resource leases. The two resource lease tools are restricted to eligible managed runs. Authenticated MCP clients can discover tools through tools/list, but the board has no dedicated tool catalog or per-tool usage statistics.

## Installation problems

Integrate the existing MCP installation inspection into the board's Problems view.

- Show a non-blocking warning when repository MCP configuration is missing, with a direct link to the Codex MCP section in Board settings.
- Show actionable inspection or configuration errors when the state is ATTENTION. Distinguish an unsuccessful inspection from a confirmed missing installation.
- Automatically clear the warning when a subsequent inspection confirms CURRENT.
- Reuse inspection results and refresh them appropriately after installation, branch changes and explicit status checks. Avoid remote Git operations on every board render.
- Keep the existing explicit installation action and its safeguards. Never install, commit or push automatically when displaying Problems.

Missing repository configuration must not pause ticket processing or imply that managed agents cannot use MCP.

## Tool catalog

Extend the existing Codex MCP section in Board settings with an expandable tool catalog. Provide a read-only board-scoped GET endpoint at `/r/{id}/settings/mcp/tools` for the catalog and usage information.

Obtain tool definitions from the same source used by the MCP server registration. Avoid a separately maintained list. Include each tool's name, description, input parameters, types, required fields and availability restrictions. Clearly identify tools restricted to eligible managed runs without changing existing authorization or discovery behaviour.

Keep the existing installation controls and present the catalog using the compact, aligned Board settings design. Show a summary of registered tools, tools used and total calls. Make individual tool details expandable and usable on narrow screens.

The catalog describes server capabilities. It must not claim that a particular client has established a working connection.

## Usage statistics

Record actual authenticated tool invocations at the MCP server through shared instrumentation covering all registered tools. Keep statistics isolated by board and tool.

Show total calls, successful calls, failed calls and last invocation in the catalog. Include first invocation, last successful invocation, calls during the last seven and thirty days, and managed agent versus independent client usage in the expanded details.

Distinguish client origins explicitly when issuing MCP access. Managed read-only runs must remain distinguishable from independent clients even when neither has a resource lease run attached.

Count each invocation once, including tool-level error results and execution exceptions. Exclude discovery, initialization, rejected authentication and visits to the settings page. Preserve tool behaviour if statistics recording fails.

Persist daily aggregates and lifetime counters outside Git using the existing DBO and service conventions. Support concurrent calls and application restarts. Store only the identifiers, aggregate counters, client classification and timestamps needed for these statistics. Never store credentials, tool arguments, returned content or raw request data.

Display when tracking started and show unused tools clearly. Do not infer historical usage before tracking began. Unused tools are informational and should not generate Problems.

## Scope and verification

Keep existing MCP authentication, tool permissions, managed launch behaviour and installation transaction boundaries intact. Do not introduce automatic AGENTS.md edits, automatic repository installation, live connectivity claims or alerts based on usage thresholds. The inspection cache refresh interval and aggregate retention policy remain design decisions, subject to keeping results current and preserving lifetime statistics.

Cover the changes with offline unit tests using controlled clocks and test doubles, including concurrency and failure cases. Run the relevant targeted integration checks for Board settings, Problems and MCP behaviour, alongside the normal unit and style checks.