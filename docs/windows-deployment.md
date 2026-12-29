# Test deployments

## Open the test environment

In **Board settings → Stage hooks**, enter an HTTP or HTTPS **Test URL**
without credentials. Select **Show Open test button** and save. In **Ready
for RC**, **Open test** opens that address in a new tab without deploying.
It works with **Deploy now** hidden and even without a deployment command.
Clear the URL to remove the shortcut and stop sharing the link in notifications.

## Schedule a board’s application

1. Check **Board settings → General → Testing branch**. Open **Stage hooks →
   Application test deployments** on the same board. This works with standalone
   Canai on any supported system. No Canai deployment launcher is required.
2. Enter a trusted **Deployment command** and timeout in minutes. The default
   is 60 minutes, independent of the stage hook timeout.
3. Select any combination of triggers, then **Save deployments and hooks**.
   - **On merge to test** runs after Canai confirms a ticket publication on
     the testing branch. Merges during a build share one follow-up check.
   - **On cron** runs in the server time zone. Use minute, hour, day of month,
     month and weekday. For example, `0 9 * * MON-FRI` runs on weekdays at 09:00.
     A leading seconds field is optional. Existing daily and interval schedules
     keep their timing until edited. An interval such as `@every 75m` means
     75 minutes from startup or a schedule change.
   - **With manual button** shows **Deploy now** in **Ready for RC**. Turn
     this off to prevent manual requests while keeping deployment status visible.
4. Set **Only if new tickets merged** separately for cron and the manual button.
   It defaults on for cron and off for manual runs. Clear it to allow a rebuild
   even when the revision is unchanged. Both automatic triggers start off.
   Enabling either pauses **Begin manual test** and preserves the hook for
   when both are off. Other stage hooks keep their settings.

The command runs as the Canai user in a temporary, detached Git checkout of the
selected testing commit. For example, use `powershell.exe -NoProfile -File deploy.ps1`
or `sh deploy.sh`. Quote arguments containing spaces with double quotes. Read
`CANAI_TESTING_BRANCH` and `CANAI_TESTING_COMMIT` from the environment. Build this
checkout without pulling a newer revision. A batch has no individual ticket
placeholders. Wait for any external build and deployment to complete and exit with
zero only on success. Keep credentials outside the command and its output.

All triggers share one slot and one success record per board and testing branch.
With the merge filter enabled, the first deployment establishes a baseline at
the remote testing tip. Later checks look for new merge
commits on the branch’s first-parent history, including merges made outside Canai.
A direct commit alone does not trigger a build. One build takes the latest tip,
including any changes since the last merge. A later merge waits for the next check.
If history no longer contains the deployed revision, check the branch history before
retrying. Canai keeps the last successful branch, commit and UTC completion time
locally for each board and testing branch.

Busy and offline cron checks do not accumulate.
Failure leaves the previous success intact and the next check tries again. See
**Problems** for the last failure and `runs/<board>/deployments/` in the runtime
directory for build logs. Make scripts safe to retry after an interrupted run.

In **Manual test**, **Deployed** covers verified merges included in the successful
revision. With immediate hooks, **Hook succeeded** only confirms that the hook exited
successfully. The managed Canai board always requires the confirmed running revision.

## Manage Canai itself on Windows

Use a dedicated testing checkout with an origin remote, Git, Windows PowerShell 5.1 and
a JDK 21 with local attach enabled. Run the launcher as the account that runs Canai.
Keep the same runtime directory and launcher state directory for each deployment.

```powershell
.\scripts\restart-test.ps1 -Action install -Source C:\work\canai-test -Branch test -Port 8081 -BoardId canai
```

Install copies the controller to the per-checkout directory under
`%LOCALAPPDATA%\Canai2\test-deploy`. It downloads the pinned Caddy 2.11.9 Windows
x64 or ARM64 archive from the [official release](https://github.com/caddyserver/caddy/releases/tag/v2.11.9)
and checks its SHA-256 and the extracted executable. For offline installation place
that same ZIP in the selected `-StateDirectory` first. Rerun install to update the controller.

Use the board ID from `/r/{id}/`. The checkout's `remote.origin.url` must match the
registered repository URL exactly. Use a credential-free URL with noninteractive Git access.
Match **Board settings → General → Testing branch**. Install saves the board, checkout,
branch, origin fingerprint and port in `managed.json`. Run the printed deployment command
once to start or replace Canai. Keep the installed scripts and receipts together.
Use `-Action stop` in place of `-Action deploy` to drain and stop the managed processes.
Stop once before upgrading a running single-port launcher or
changing the public port. An occupied public port without a matching receipt blocks launch.
Standalone starts take the same runtime lock and need no proxy.

## Migrating from a testing hook

1. Disable the launcher's **Begin manual test** command under Stage hooks, including
   any custom wrapper that launches a deployment. Let existing requests finish.
   Keep unrelated hooks. Reinstall in the same state directory with `-BoardId` and
   run the printed command once. Do not paste that command into a hook.
2. Check **Manual test** on that board for the deployed commit. The managed owner
   skips the old direct hook for this installed script. The bound launcher also
   refuses the legacy queue action. Installations without a binding retain their queue.
3. In **App settings → Board defaults → Scheduling**, turn on **Automatic test deployments**
   and save. It starts off. Choose a positive whole number of minutes (default 10).
   The first check runs one interval after enabling, changing the interval or opening
   the replacement. Disabling prevents future checks. An admitted deployment can finish.

On the managed Canai board without a project deployment command, **Deploy now**
checks Canai itself immediately, even with the timer off. If a project command
is configured, the button runs that command instead. The automatic Canai check
and manual launcher check skip unchanged revisions. They share the launcher lock and replace the app
once for all boards. Only an explicit operator `-Action deploy` can force a rebuild
at the same revision. Release Candidate and agent upgrades remain separate.

The toolbar distinguishes a request from an active check, failure and the deployed
revision. The tick on a managed ticket requires its current verified testing merge to
be an ancestor of the confirmed running revision. Evidence refreshes in the background.
If a tick is missing, check the testing branch and local source history. If deployment
is unavailable, check the board ID, exact origin URL, branch, installed scripts and
running receipt. Reinstall and run the printed command after changing the binding.
Check the newest `deploy-*.err` and `deploy-*.log` on failure. Verify the running owner
before retrying an uncertain request. Never remove a lock or receipt to force a retry.

## What happens during a managed restart

Managed ticket runs and ongoing investigation turns continue across replacement.
Once the agent accepts a resumable investigation, the current application keeps
streaming its output and serving its MCP calls during preparation, including any
rebuild if the testing branch advances. This also applies to messages accepted
while ticket workers finish.

Canai waits for single-use requests, Git operations, local writes and admitted
application deployments. At the final switch, it disconnects the remaining
investigations from the old application and waits for their observers to exit
before releasing ownership. The agent keeps the invocations running.
The replacement reconnects to outstanding runs and collects retained responses
before admitting competing work. Queued tickets and later workflow steps resume
under normal priorities, worker limits and the app-wide pause. Saved restart
preferences from earlier versions are ignored.

When a restart begins, Canai cancels the AI step of scheduled repository instruction
reviews and waits for those processes to exit. The checks remain due after the
restart or a rollback. Reviews you start manually can finish.

New ticket starts wait for the replacement. Canai does not wait for answers, manual tests
or recovery of blocked work. Blog publishing and notification delivery, including
**Send test**, continue until the final handover.

## Handover and recovery

* The browser and independent local MCP clients use `http://127.0.0.1:8081` by default.
  The two JVM listeners and Caddy administration listener use private loopback ports.
  Keep the host and local account trusted. Do not forward the administration port or JMX.
  Use the PID in `running.json` to issue a board credential via local JMX. Supply it only
  through the client environment. A handover copies unexpired read-only verifiers in
  memory and preserves the original expiry. Managed ticket runs use the agent listener.
* The launcher serializes deployments, checks release compatibility, builds a private
  JAR and matches HTTP identity with Spring readiness over local JMX. It checks Git
  again after preparing the handover. Later builds still use
  the old public instance. At handover, Canai stops new submissions and deliveries.
  It waits for publishing and delivery attempts to record their outcomes and for
  remaining requests, including reads that can open board storage, to finish before
  saving drafts and releasing `runtime.lock`.
  Pending retries stay queued for the instance that opens admission after the switch or rollback.
* The standby acquires ownership, invalidates caches and stays closed to work.
  The launcher uses [Caddy's configuration API](https://caddyserver.com/docs/api)
  to switch routes and checks the new public instance ID before opening admission.
  It verifies normal service before publishing the receipt and retiring the old JVM.
  Session renewal preserves open forms. Check whether an uncertain submission succeeded
  before resubmitting it.
* Before commit, failure releases the candidate lock before reopening the old instance
  and restoring routing. After commit, recovery keeps the new owner. If the launcher
  itself exits, rerun deploy with the same settings. Keep `pending.json`, `retiring.json`,
  `proxy.json` and `running.json` intact for reconciliation. Check `deploy-*.log`,
  `deploy-*.err`, `proxy-*.err` and the app logs in the release directory.

## Release JAR retention

Rerun `-Action install` in the same mode and state directory to update an existing
launcher. After a successful deployment, the launcher keeps the activated application
JAR and the JAR used by the live agent. These may be different builds, even at the
same commit. A verified agent upgrade can free the older JAR once both processes
have stopped using it. There is no extra rollback copy.

Cleanup runs under the deployment lock after handover and retirement. A failed
deployment leaves the JARs in place. Cleanup waits for confirmed process receipts
and a working public route. Resolve an interrupted handover with the normal
deployment procedure above. After a failed or interrupted agent upgrade, check the
service and retry the upgrade. Cleanup waits for a verified upgrade.

Only recognized Canai JARs directly in launcher build folders under `releases`
are removed. The folders, application and agent logs, receipts and unrelated files
stay in place. A locked file produces a warning in the launcher output without
failing deployment. The next successful deployment or check, even at an unchanged
revision, checks ownership again and retries obsolete files.

## Agent service

Reinstall the launcher when upgrading from an application-only installation. The first
deployment drains the older application once. The launcher checks the application JAR,
starts a separate Java process from the release with `--agent-service`, and verifies its
versioned local JMX interface. A compatible `agent.json` receipt is reused on every
ordinary deployment. Keep its release JAR and the service logs (`agent.log` and
`agent-errors.log`) in place until the service exits. The agent has its own runtime
lock. Standalone application starts retain in-process execution.

### Check and upgrade the running agent

Open **App settings → Board defaults → Agent service**. This is available for both
**Begin manual test** hook installations and board-managed testing deployments.
A standalone process has no separate agent. **Agent outdated** means the running
service lacks execution requests, board tool forwarding or private chat support.
Versions that save raw replies can expose private download links. Canai blocks
new investigation chats on those versions while ticket work can continue.

Agents with private chat and MCP approvals can run read-only investigations
even if they lack [one-time shell commands](investigation-exports.md#one-time-shell-commands).
Commands requiring extra access stay blocked. Upgrade once to enable the relay.
Canai supplies the session settings and handles provider requests. The agent keeps
the live connection and pending state in memory through application handovers.
Additional approval types can use this relay on a normal Canai deployment.

For an unavailable process or a failed capability check, inspect the service
logs and the local JMX connection.

**Upgrade agent** is also available for intentional updates to compatible agents.
Confirm the interruption across **all boards**. New ticket starts pause immediately.
Existing workers, interactive requests and local changes finish before shutdown.
Canai builds the latest testing branch after that wait and checks again for changes.
Both services restart from the same release, even at an unchanged commit. Open
pages reconnect and renew their sessions. Queued tickets follow the existing worker
limits and **Enable work again on start** setting. Leave the page open for progress.
Only **Upgrade verified** confirms the running route, release and required tools.

The app uses its bundled launcher with the existing installation directory and
deployment lock. A hook installation needs no `managed.json` or scheduling change.
For older receipts without a branch and origin, the dedicated checkout must match
a registered repository and its testing branch. Keep the original working directory,
launcher files, proxy and process receipts together. Rerun install in the same mode
to update the installed scripts used by future external commands. Hook requests and
managed checks skip unchanged commits. Neither those requests nor ordinary deployment
will replace a running agent. An outdated service can keep implementations local
until you explicitly upgrade it.

If an upgrade fails before shutdown, check that the previous owner is serving.
Inspect `upgrade-*.err`, `upgrade-*.log`, `upgrade.json` and release logs in the
launcher directory. Check the checkout, branch, origin, owner and process receipts
before retrying. After an interrupted stop, use the installed launcher's existing
recovery procedure with the same settings. Never infer success from submission
or delete receipts to bypass a busy deployment.

Use `-Action stop` to finish admitted workers and interactive operations, shut down
the application and drain the agent JVM. Use `-Action upgrade-agent` to perform that
full stop and replacement after building. The command waits for any earlier
deployment to finish before stopping the board. Requests from App settings
report a busy deployment immediately. This maintenance operation causes downtime.
Use it for an intentional harness adapter update, including changes to the executable
environment, and after installing a launcher for a new protocol. A protocol or runtime
mismatch blocks activation. Do not delete a receipt or run an older application against
a runtime with outstanding work.

### Ownership and connections

* The service and application use the JDK's same-account local Attach connector.
  Managed processes advertise 127.0.0.1 for Java callbacks by default so a change
  of network adapter does not change how they reach each other.
  The AgentV1 interface checks the current application instance for submission,
  cancellation and acknowledgement. The AgentBoardV1 callback takes an application
  read permit for live board reads. Protect the local account, runtime files and
  JMX access as administrative capabilities. Keep remote management disabled.
* The agent JVM owns the private loopback MCP listener. Each invocation receives a
  fresh credential with the original two-hour expiry, board registration, knowledge
  revision and tool restrictions. If the Java connection breaks, the agent reopens
  it to the same process or waits for the next board to attach. Pending reads keep
  their original revision. Runs with resource leases can wait up to ten minutes for
  board reads. Other reads wait up to 45 seconds. Lease requests, timeouts and
  releases use the same service queue throughout. Local repair verification shares
  that queue.
* Upgrade the agent once to enable live board tool discovery. The application then
  supplies the tool list and validates arguments on every call. Adding a board tool
  or extending its schema only requires an application deployment. Resource leases
  and test timing remain local to the agent.
* Each replacement loads and checks the MCP input validator before reporting standby
  readiness. If the check fails, the current application keeps serving the agent.
  Forwarded calls reuse the validator even on JMX threads without an application
  class loader.
* During handover the agent retries discovery for up to 45 seconds. If the application
  is still unavailable, the request returns an MCP error. The agent never returns a
  stale or partial catalog. Canai starts Codex with a required server and a 60-second
  startup timeout. Existing runs can retain earlier instructions and tool schemas,
  so keep changes backward compatible until those runs have finished.
* Implementation runs use Git in the ticket checkout. Configure Git access for
  the service account on the board origin. The checkout uses the registered URL
  and SSH identity when configured. Canai keeps GitHub App tokens out of the checkout.
  The agent merges into the latest testing tip, pushes normally and reports the
  revisions in its structured reply. After an interrupted push, check the remote
  history before repeating the work.
* Older implementation exchanges retain their original testing tools during
  handover. The relay can wait up to ten minutes for the same exchange to
  reattach. Only those exchanges can retry a confirmed testing tool outage.
* Design, implementation, merge, revert, YOLO, maintenance planning and
  verification can detach. The application waits for any Git, recording and workflow
  mutations already in progress. The new owner adopts each reserved exchange with
  a fresh ticket lease token before allocating spare slots. It observes the same
  execution or collects the retained reply. A paused queue still collects prior work.
  Results use the saved prompt contract and original completion time. Recording the
  exchange precedes acknowledgement. A lost acknowledgement is retried from the saved
  response. A deliberate retry creates another exchange.
* The service launches every managed harness invocation. Canai selects the prompt,
  resolves permissions, checks the structured reply and records the outcome.
  For ongoing investigation turns the service keeps the live call and its output in
  memory across an application switch. The new owner reconnects to the same attempt
  with its original reply contract. It does not pull Git or start the model again.
  Private calls leave no ticket receipt. An agent upgrade waits for all calls to finish.
* Canai still waits for operations tied to a single request or approval, including
  advice, rewrites, classification, authorized YOLO investigations and local repairs.
  Background dreaming retains its existing yield and cancellation policy.

### Interrupted service

A service crash can leave a live child without its output reader. Redeploy to start a
replacement service. Completed results remain collectible. Canai never resubmits an
unconfirmed exchange. Check the application log and the service's local
`org.tubalabs.canai:type=AgentV1` operations `outstanding()` and `inspect(run)`.
An unknown run or unmatched receipt holds the affected ticket for review. Other
tickets can use available slots. Preserve the
ticket lease, workspace and `agent/runs/<exchange>` directory under the runtime.
Restore missing board registrations and storage first. Inspect the reservation,
process identity, workspace changes and any external effects. Confirm the original
process and descendants have exited, including any build it started. An absent PID
record alone cannot establish that nothing ran.

Only after that investigation, if the outcome cannot be recovered, invoke
`confirmStopped(run, board, ticket)` on the replacement service using the exchange
UUID, board ID and full ticket ID. This refuses a known live child or terminal result.
It records an execution failure for collection through the normal workflow. Review
partial changes before explicitly requesting a retry. The service keeps the reservation
as a duplicate-prevention receipt after acknowledgement and removes the retained reply.
Keep the local execution logs private.

## Windows process ownership

Each Codex launch uses a dedicated Windows job assigned at process creation.
This needs Windows 10 or Windows Server 2016 or later. If Windows cannot
create the process in its job, the launch fails. The long-lived agent owns
the job through application handovers. Stopping that agent unexpectedly
closes its jobs immediately. In standalone mode the launching application
owns them. On upgrade, restart the agent after its runs drain to pick up the
new launcher. See [application cleanup and YOLO](remote-yolo.md#application-cleanup-on-windows).

## Windows measurement

Use Node.js 22 or newer and Chrome or Edge. A cached Caddy archive in
`target` avoids a network download. The focused drain check runs the Windows
launcher, browser, offline Codex adapter and local Git remote in a disposable
installation. It holds a write until the old owner stops admitting work,
publishes another commit, then finishes the write. It checks that the new
owner serves that commit and collects the original harness response, lease
usage and timing across the handover.

```powershell
.\mvnw.cmd -Pmanual-integration '-Dtest=PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain' test
```

Use the **extreme** scenario when changing server or proxy timeouts, agent
upgrades, recovery, deployment controls or release retention. It deliberately
keeps a slow HTTP request open for over 30 seconds and launches multiple
real JVMs. It can take several minutes. Select it explicitly.

```powershell
.\mvnw.cmd -Pmanual-integration '-Dcanai.deployment.extreme=true' '-Dtest=PowerShellDeploymentIT#slowClientSurvivesUpgradesAndRollback' test
```

This run also verifies the legacy upgrade, the managed deployment button,
schedule persistence, rollback, JAR retention and a real Windows file lock.
After both scheduled commits are available, the fixture signals the next
one-minute tick. The production scheduler still chooses the interval and
dispatches the deployment. The agent remains active across replacements.

The controller reports route reload through public identity verification, and elapsed
time from requesting relinquishment through commit. Independent status probes report the
interval between the last old and first new response. This gap includes the sampling
delay. Separate asset requests exercise normal servlet admission. A failed GET, proxy error
or unexpected POST fails the test. The sampled write pause runs from the first explicit
restart rejection to the next successful preview. Zero means no rejection was sampled.
Browser recovery runs from the first observed new normal response to the browser's
reconnection event with a renewed token and retained edit. The test also waits for a
second investigation snapshot. These measurements carry no latency guarantee.
