## Purpose

Give developers and AI agents a continuously updated understanding of the project's structure while reducing repeated source exploration. Indexing and maintaining the documentation must consume zero AI tokens.

Integrate [Codebase Memory](https://github.com/DeusData/codebase-memory-mcp) using its local code analysis, MCP capabilities and CBM Lens architecture explorer.

## Board settings

Add an optional Codebase Memory setting, disabled by default and independently configurable per board. Follow the existing Board settings conventions and ui-design skill.

Show whether the executable is available, whether indexing is enabled, the current indexing status and the indexed testing revision. Provide actionable feedback when indexing fails.

## Automatic indexing

- Index the board's configured testing branch and automatically refresh the index when that branch advances.
- Use incremental updates where supported. Keep indexes isolated by board and outside version-controlled project content.
- Exclude ticket-specific checkouts and Canai's board data checkout. Agents must inspect ticket-specific changes directly.
- Handle testing branch changes, interruptions and indexing failures without presenting outdated information as current.
- Disabling the feature stops automatic indexing and removes access through Canai for that board.

## AI integration

Expose targeted, read-only Codebase Memory queries through Canai's existing board MCP infrastructure. Allow agents to discover symbols, dependencies, callers and affected components without loading the complete graph into their prompts.

Make the indexed revision available to agents. Treat results as supporting technical evidence and preserve existing Product knowledge, Lessons and source verification requirements. Agents must remain able to work normally when Codebase Memory is disabled or unavailable.

## Human access

Provide a discoverable way to open CBM Lens from the board and explore the indexed project's architecture, source relationships and dependencies. Preserve board isolation and existing access controls.

## Installation

Require an installed Codebase Memory executable. Enabling the setting must never automatically download or install software.

When the executable is missing, provide manual installation guidance and offer both installation ticket shortcuts whenever their respective workflows are available.

- **Maintenance** — Add a dedicated Codebase Memory installation capability to the existing controlled Maintenance workflow. Support its normal planning, approval, execution and verification stages while preserving existing Maven installation behaviour.
- **YOLO** — Offer a prefilled installation ticket through the existing YOLO workflow, subject to board enablement, operator permissions and explicit execution authorization.

Both shortcuts must leave ticket creation and execution under human control. Detect the installed executable after successful installation so the user can enable indexing.

## Scope and constraints

Use local structural analysis for index generation and refresh. Exclude AI-generated documentation, model-powered background processing and automatic indexing of active ticket branches. The objective is to reduce AI exploration costs without adding recurring documentation token costs. Existing AI-assisted ticket workflows retain their normal usage behaviour.