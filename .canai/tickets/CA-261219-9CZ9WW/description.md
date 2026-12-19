## Objective

Keep Canai available during automated deployments of the testing branch on Windows. Aim for a switchover measured in milliseconds by starting the replacement while the current instance is still serving users.

## Background

The existing Windows deployment hook builds a release, drains and shuts down Canai, checks for newer commits and potentially builds again before starting the replacement JVM. This leaves users without service throughout startup and any additional build.

Use Caddy 2 as a persistent reverse proxy managed by the existing PowerShell launcher. Keep the browser address unchanged, using port 8081 by default. Run the active and standby Canai instances on separate private loopback ports and switch Caddy's upstream through its administration API.

## Deployment lifecycle

- Extend the existing install, queue, deploy and stop actions to manage Caddy and both application instances. Keep installation transparent to users and retain configurable ports, deployment serialization, process identity checks, release logs and overlapping hook handling.
- Build and start the replacement in standby mode while the current instance remains usable. Verify application readiness beyond simply checking whether a TCP port accepts connections.
- Preserve the existing requirement to deploy revisions published while active work finishes. Perform any additional build and warm-up while the existing instance remains available.
- Separate finishing active work from relinquishing ownership and shutting down. Keep ordinary interaction available for as long as safely possible. Minimize the final write pause.
- Complete admitted operations, checkpoint transient state, transfer exclusive ownership, activate the replacement and switch Caddy's upstream. Verify the new instance through the public address before retiring the previous JVM.
- Keep the previous instance usable if preparation fails. Design recovery for failures during activation or proxy switching, including the current irreversible worker shutdown and admission cutoff. Never allow two active writers during recovery.

## Application responsibilities

Introduce an explicit, platform-independent lifecycle for standby, readiness, draining, activation and retirement. Build on RestartAdmission and WorkDrain. Keep Caddy configuration and operating-system process management outside the application lifecycle.

Only one instance may own ticket processing, AI operations, board synchronization and shared persistent writes. Existing in-memory ticket locks do not coordinate separate JVMs. Prevent standby startup tasks from mutating shared storage or consuming handover data. Refresh cached board state when ownership transfers.

Adapt DraftHandoff to support drafts saved after the replacement JVM started. Preserve ownership, expiry, single-use restoration, rewrite history and release registration receipts. Retain session renewal, automatic reconnection and protection against replaying uncertain submissions.

Preserve streaming investigation updates and authenticated board MCP access. Managed agents should continue connecting directly to their owning JVM during drain. Provide a stable endpoint for independently configured local MCP clients without weakening BoardMcpController's locality and authentication checks. Keep proxy administration private.

## Verification and design decisions

Extend PowerShellDeploymentIT and the relevant application tests. Measure the routing interruption, write pause and browser recovery separately. Establish a repeatable Windows measurement before committing to a numerical latency guarantee.

Resolve during design how the launcher obtains and verifies Caddy, how exclusive ownership and rollback are coordinated, and how the stable external MCP endpoint is maintained.

## Scope

Deliver the Windows version. Keep ordinary standalone Canai startup supported. Preserve portability for a future deployment controller without implementing Docker images, WSL2 deployment or Linux launch scripts in this ticket.