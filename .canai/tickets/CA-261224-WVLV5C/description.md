Add concise guidance under **Board MCP** in the root `AGENTS.md`. Describe the intended architecture without listing existing violations.

- Require every mandatory AI decision and deliverable in the final response schema. Canai validates the reply against that schema and enforces workflow invariants in code.
- Explain that an MCP input schema validates a tool call only if the agent makes it. Never rely on a tool call or on parsing free-form prose to obtain a required final result.
- Canai supplies mandatory context directly. Use read-only MCP lookups for optional information.
- Require an explicit justification for operational MCP calls: the agent needs an intermediate result to continue, such as a resource lease grant before starting expensive work or feedback from testing integration.

Change only the root `AGENTS.md`. Preserve existing tool compatibility, handover and testing instructions. Leave workflows, prompts, tools and Product knowledge unchanged.