In Git view, let users plan and track Sequential subtasks in one numbered list of expandable rows throughout the parent ticket’s lifecycle.

- Before execution, make rows the primary editor during ticket creation and in To do. Give each subtask only a title. Keep all instructions in the parent Description.
- Support adding, renaming, removing and reordering rows with pointer and keyboard controls. Preserve titles and order through validation errors and saves.
- Keep bulk paste: trim each line, skip blank lines and create one row per remaining line, preserving order and duplicates. Support existing tickets, Create with AI drafts and lists of 30,000 items.
- Once execution starts, keep the same rows read-only but expandable through completion. Show overall progress, the current row and each row’s status and attempt count. Expand a row to inspect each attempt’s outcome, verification evidence, failure details and any Git commits.
- Preserve existing execution history. Keep each row’s history distinct even when titles repeat.
- Count “No change required” as completed with evidence and no commit.
- Keep one parent board card showing progress, sequential execution on one branch and existing recovery actions. Subtasks have no independent ticket lifecycle, priorities, dependencies or board placement.
- Verify the sequence as a whole. Perform one final testing merge only when eligible under existing rules. No merge is required when every item is marked “No change required”.