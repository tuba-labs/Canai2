Add an explicit board-level action that installs the board's MCP connection details into the connected source repository's saved testing branch, currently test. This enables Codex sessions opened independently in the repository to discover Canai's read-only knowledge and ticket tools.

Place the action in Board settings near the Git branch settings using the ui-design skill. Show the saved target branch, explain that the action commits and pushes project configuration, and display whether the configuration is missing, current or requires attention. Keep this action separate from saving ordinary settings and from application-wide defaults.

Use a supported project-level Codex MCP configuration format. Generate portable, board-specific connection details using the same service contract as managed sessions. Resolve the precise client configuration, endpoint discovery and authentication arrangement during design. Never commit access tokens, credentials or machine-specific absolute paths.

Use the existing board Git access and publication boundaries to create a narrowly scoped commit against the latest verified testing head. Preserve unrelated configuration and existing MCP servers. Handle conflicts, branch movement, missing permissions and interrupted publication safely. Verify the resulting remote revision and refresh the source checkout without disturbing local changes or pinned ticket workspaces.

The action must never directly update the deployment branch, canai-board or a ticket branch. The configuration will follow normal source release history when the testing revision is subsequently released. Installing it is optional for Canai-managed runs.

Depends on CA-261218-7E4A8B.