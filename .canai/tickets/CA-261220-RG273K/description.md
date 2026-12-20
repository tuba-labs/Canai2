Introduce YOLO as a separate ticket type for delegating general computer tasks to Codex with unrestricted execution within the operating system account's existing privileges.

For example, a user could ask Codex to ensure npm is installed, read a website, compose a table, save it as an Excel spreadsheet in Documents and launch a specified program with the spreadsheet as an argument.

Implementation tickets currently require Git changes and integration. Maintenance tickets support predefined operations executed by Canai. YOLO tickets should support arbitrary tasks executed directly by Codex while preserving the board's tracking and human acceptance workflow.

## Board settings

Add a dedicated YOLO tickets section below Ticket defaults with two settings.

- **Enable YOLO tickets** — default false.
- **Require YOLO tickets to be planned first** — default true. Disable this control while YOLO tickets are disabled.

Store both settings locally per board registration, following the existing publishing consent pattern. Clearly explain the risks of unrestricted execution, including access to personal files, installed programs and untrusted web content.

Keep YOLO independent of the ordinary Mark ready and Skip design defaults. Require a deliberate local action to authorize execution. Disabling YOLO must prevent queued tickets from starting further execution. Imported ticket state must never grant execution permission on another machine.

## Workflow

When planning is required, marking the ticket Ready starts read-only planning. Present the proposed operations, affected resources, expected effects and verification steps in Needs input. Support Approve, Request changes and Reject. Approval authorizes autonomous execution without further routine permission prompts.

When planning is disabled, explicitly marking the ticket Ready locally authorizes autonomous execution immediately, subject to scheduling and dependencies.

Use dedicated prompts and structured responses for YOLO work. Introduce a distinct Codex harness access mode using its unrestricted execution capability. Preserve the existing access restrictions for all other ticket types. Planning remains read-only. Explain that plan approval provides human oversight but cannot technically constrain an unrestricted execution process.

Reuse existing ticket registration, editing, priorities, dependencies, engine selections, testable goals, interviews, comments, attachments, progress, notifications, execution history, timing and token accounting. Record outcomes and verification evidence without recording credentials. Handle interrupted execution without blindly repeating potentially irreversible actions.

Successful execution moves directly to Test for human acceptance. Acceptance completes and archives the ticket. Failed acceptance supports rework under the applicable planning policy.

## Exclusions

YOLO tickets require no implementation branch, source modification, commit, merge, deployment or release membership. Do not automatically invoke ordinary implementation or deployment hooks.

Never include YOLO tickets in the development blog, regardless of publishing settings. Exclude their reports, screenshots, videos and blog announcements. Preserve the existing Implementation-only publication rule.

## Open question

Should YOLO ticket records, attachments and execution exchanges remain entirely local, or follow the existing opt-in board history synchronization policy? Resolve this during design. Execution authorization and YOLO settings must remain local in either case.