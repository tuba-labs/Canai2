Make the board's read-only MCP service available automatically to Canai-managed Codex sessions that work with repository knowledge or tickets. Cover design, implementation, resumed work, ticket rewriting, investigations and investigation-to-ticket drafting, including resumed and forked investigation threads.

Extend the harness boundary to carry board-scoped connection information separately from rendered prompt text. Keep Codex-specific configuration in the Codex integration and retain the existing HarnessRunManager scheduling, workspace access restrictions, cancellation and timeout behaviour. Preserve compatibility with harnesses that do not implement MCP support.

Managed sessions must work without requiring a committed repository configuration. Avoid duplicate registrations when a repository already contains the corresponding Canai MCP setup. Keep credentials and runtime connection secrets out of prompts, ticket history and source control.

Give users a useful diagnostic when MCP is unavailable. Preserve the existing full ticket context and inline facts, and provide an explicit failure or recovery path when required referenced knowledge cannot be loaded.

Depends on CA-261218-3CK7MC.