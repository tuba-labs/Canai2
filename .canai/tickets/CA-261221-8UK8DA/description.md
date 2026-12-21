Add an Agent permissions page alongside Prompt templates in App settings and Board settings. Users should be able to understand what they are trusting Canai and its agents to do, even if they never change a default.

Follow the prompt editor's activity selector and settings design. Show the permissions associated with each activity, why they are needed, and whether they are fixed or influenced by existing settings. Include a concise permission summary in the prompt editor with a link to the corresponding activity and settings scope.

Explain each restriction using four distinct enforcement labels.

- Sandbox — restrictions applied by the agent harness.
- Canai — access and operations controlled by application code.
- Automatic review — eligible requests evaluated by a separate AI reviewer.
- Instruction only — behavior that depends on the agent following instructions.

Cover filesystem access, additional writable directories, command execution, network restrictions, approval policy, board knowledge, ticket history, resource leases and Git publication where applicable. Explain that read-only access can permit reading outside the repository. Distinguish actions performed by the agent from actions Canai performs on its behalf.

Derive the displayed information from the same definitions and decisions used to launch agents and authorize tools. Reuse the existing harness request, prompt type and MCP access contracts. Avoid maintaining an independent permission matrix that can silently drift from execution behavior. Describe configured restrictions accurately and identify behavior that depends on the harness or runtime configuration.

Expose existing configurable choices through links to their current settings, including YOLO and Dreaming. Preserve existing local authorization requirements and workflow safeguards.

This first version focuses on transparency. Introducing new permission overrides, changing agent access, modifying prompts or weakening safeguards is outside scope. Whether users should later be able to restrict individual permissions at app or board level remains open.

Follow the ui-design skill, existing board settings navigation and search conventions. Verify the rendered views in a browser and cover permission resolution and settings navigation with automated tests.