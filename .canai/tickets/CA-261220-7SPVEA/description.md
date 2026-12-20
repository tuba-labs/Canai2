In Board settings under Codex MCP, the current status can read `Missing 91f5be00b9`. This makes it unclear what is missing and whether the commit itself is missing.

Replace the ambiguous status with clear, human-readable wording. For example:

**Repository MCP configuration is missing**

Checked commit: `91f5be00b9`

Explain that the repository configuration is intended for independently launched Codex sessions. Canai-managed runs receive MCP access automatically, and this warning does not pause ticket processing.

Give the checked commit its own label wherever a revision is displayed. Continue displaying the first ten characters of the actual revision. Hide the commit label when no revision is available.

Keep the presentation compact and consistent with the existing settings layout. Preserve existing diagnostic messages, installation guidance, buttons and their availability rules.

Limit the change to presentation. Leave MCP detection, installation, Git operations and ticket processing unchanged.