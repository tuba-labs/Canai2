Canai must obtain every required AI decision and deliverable from a validated final reply. Never rely on a tool call or on parsing free-form prose for a required final result: an MCP input schema validates a call only if the agent makes it, and the wording of an answer can change.

- Apply the existing Board MCP rule in `AGENTS.md` without changing that file. Update the affected prompts, versioned reply schemas and workflow consumers together.
- Supply required context directly. Keep read-only MCP lookups and timing telemetry optional.
- Preserve operational MCP calls when the agent needs an intermediate result to continue. Explain that need for each retained call, such as a resource lease before expensive work or testing integration feedback on conflicts and concurrent publication.
- Have Canai enforce permissions, human approvals, limits and workflow state before applying changes or advancing a workflow.
- Preserve existing review and editing, prompt overrides, saved replies, in-flight runs and recovery across handovers.
- Cover omitted or invalid results, retries and interrupted runs with offline fixtures. Verify the combined changes once under the repository rules.