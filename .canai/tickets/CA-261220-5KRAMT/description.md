Introduce MAINTENANCE as a first-class ticket type alongside IMPLEMENTATION and RELEASE_CANDIDATE. Allow users to delegate operational work to Canai while retaining the planning, oversight, verification and traceability of ordinary tickets.

Examples include cleaning up obsolete local files, checking backup integrity, auditing configuration, repairing board data, diagnosing deployment problems and installing missing development tools such as Maven or a JDK.

## Workflow

1. The user creates a Maintenance ticket with a description, testable goals, priority and permitted execution scope.
2. When Ready, the ticket enters Running. The agent performs a read-only inspection and prepares a concrete plan describing the proposed operations, affected resources, required privileges, expected effects and verification steps.
3. The ticket enters Needs input. Present the plan with explicit Approve, Request changes and Reject actions. Request changes returns the ticket to planning with the feedback. Reject cancels the proposed work.
4. Approval automatically queues the ticket for execution. Approval applies exclusively to the reviewed plan. Additional operations or expanded permissions require renewed approval.
5. Execute the approved operations, verify their results and record evidence of what actually happened.
6. Move the ticket directly to Test for human acceptance. Acceptance completes and archives the ticket independently of a release. Failed acceptance returns it for rework through the planning and approval workflow.

## Execution permissions

Support explicit scopes for read-only inspection, repository maintenance, authorized local filesystem operations, host environment configuration and administrator-level operations. Clearly communicate the requested access and affected resources before approval.

For software installation, use structured operations validated and executed by Canai. Present the package, version, trusted source, installation scope and required privileges for approval. Avoid granting agents unrestricted machine access. Require explicit authorization for elevated privileges and destructive operations.

Bind authorization for host modifications to the local machine. Synchronizing ticket history through canai-board must never transfer permission to execute operations on another machine. Coordinate maintenance with active workers to prevent conflicting changes. Handle interrupted execution without blindly repeating potentially destructive operations.

## Integration with Canai

Reuse existing ticket registration, editing, priorities, dependencies, goals, interviews, comments, attachments, notifications, execution history, timing and token accounting. Provide dedicated maintenance prompts and structured reply validation for planning, execution and verification. Preserve the reviewed plans, approval decisions, execution results and verification evidence in ticket history without recording credentials.

Adapt worker eligibility, workflow dispatch, manual testing, completion and dependency handling to support maintenance without requiring a tested Git merge. The current implementation workflow assumes an implementation checkout, publication and integration. Keep those requirements intact for ordinary implementation tickets.

Maintenance must have no mandatory implementation branch, source modification, commit, compilation, merge, deployment, release membership or public blog post. Compilation and other checks may be performed when relevant to the approved task. Existing implementation and deployment hooks must not run automatically for maintenance.

## Design decisions to resolve

Determine how repository maintenance that genuinely requires version-controlled changes should integrate with the existing Git workflow. Define the supported installation providers, privilege elevation mechanism and recovery behaviour for partially completed operations. Keep ordinary software development in the existing implementation workflow.