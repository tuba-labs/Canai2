# Windows testing deployments

Use a dedicated testing checkout with an origin remote, Git, Windows PowerShell 5.1 and
a JDK 21 with local attach enabled. Run the launcher as the account that runs Canai.
Keep the same runtime directory and launcher state directory for each deployment.

```powershell
.\scripts\restart-test.ps1 -Action install -Source C:\work\canai-test -Branch test -Port 8081
```

Install copies the controller to the per-checkout directory under
`%LOCALAPPDATA%\Canai2\test-deploy`. It downloads the pinned Caddy 2.11.9 Windows
x64 or ARM64 archive from the [official release](https://github.com/caddyserver/caddy/releases/tag/v2.11.9)
and checks its SHA-256 and the extracted executable. For offline installation place
that same ZIP in the selected `-StateDirectory` first. Rerun install to update the controller.

Use the printed command for the testing hook. It queues a hidden deployment and returns.
Append `-Action deploy` for a synchronous run or `-Action stop` to drain and stop the
managed processes. Stop once before upgrading a running single-port launcher or
changing the public port. An occupied public port without a matching receipt blocks launch.
Standalone starts take the same runtime lock and need no proxy.

## Choosing what finishes before restart

Choose **Board settings → Scheduling → Restart behaviour** and save the settings.
The launcher checks each board when preparation starts.

* **Drain current work** is the default. Running workers finish. Queued tickets and
  any subsequent workflow steps wait for the replacement.
* **Drain all work** also processes the existing queue, including automatic next steps
  and Ready tickets whose prerequisites become verified during the drain. Normal
  priorities, worker limits and the app-wide pause still apply.

New submissions wait for the replacement. Canai does not wait for answers, manual tests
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
  JAR and matches HTTP identity with Spring readiness over local JMX. It waits for all
  boards to finish their selected work, then checks Git again. Later builds still use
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

## Agent service

Reinstall the launcher when upgrading from an application-only installation. The first
deployment drains the older application once. The launcher checks the application JAR,
starts a separate Java process from the release with `--agent-service`, and verifies its
versioned local JMX interface. A compatible `agent.json` receipt is reused on every
ordinary deployment. Keep its release JAR and the service logs (`agent.log` and
`agent-errors.log`) in place until the service exits. The agent has its own runtime
lock. Standalone application starts retain in-process execution.

Use `-Action stop` to finish admitted workers and interactive operations, shut down
the application and drain the agent JVM. Use `-Action upgrade-agent` to perform that
full stop followed by deployment. This maintenance operation causes downtime.
Use it for an intentional harness adapter update, including changes to the executable
environment, and after installing a launcher for a new protocol. A protocol or runtime
mismatch blocks activation. Do not delete a receipt or run an older application against
a runtime with outstanding work.

### Ownership and connections

* The service and application use the JDK's same-account local Attach connector.
  The AgentV1 interface checks the current application instance for submission,
  cancellation and acknowledgement. The AgentBoardV1 callback takes an application
  read permit for live board reads. Protect the local account, runtime files and
  JMX access as administrative capabilities. Keep remote management disabled.
* The agent JVM owns the private loopback MCP listener. Each invocation receives a
  fresh credential with the original two-hour expiry, board registration, knowledge
  revision and tool restrictions. A board read during the switch waits up to 45 seconds
  for the committed or restored application. Lease requests, timeouts and releases use
  the same service queue throughout. Local repair verification shares that queue.
* Design, implementation, Micro, merge, revert, YOLO, maintenance planning and
  verification can detach. The application waits for any Git, recording and workflow
  mutations already in progress. The new owner adopts each reserved exchange with
  a fresh ticket lease token before allocating spare slots. It observes the same
  execution or collects the retained reply. A paused queue still collects prior work.
  Results use the saved prompt contract and original completion time. Recording the
  exchange precedes acknowledgement. A lost acknowledgement is retried from the saved
  response. A deliberate retry creates another exchange.
* Interactive investigations, retries, suggestions, advice, rewrites, pricing and
  discovery finish under application admission. Their request handlers and live streams
  stay with the original application. The browser reconnects to saved investigations
  after the switch. Classification, repair planning and verification, repository cleanup
  and maintenance execution also drain locally because of their bounded categorization,
  local inspection, cleanup or single-use approval state. Background dreaming retains
  its existing yield and cancellation policy.

### Interrupted service

A service crash can leave a live child without its output reader. Redeploy to start a
replacement service. Completed results remain collectible. Canai never resubmits an
unconfirmed exchange. Check the application log and the service's local
`org.tubalabs.canai:type=AgentV1` operations `outstanding()` and `inspect(run)`.
An unknown run or unmatched receipt blocks further ticket scheduling. Preserve the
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

## Windows measurement

Run with Node.js 22 or newer and Chrome or Edge installed. An archive cached in
`target` avoids a network download. The fixture uses a disposable local Git remote,
two live handovers, a private runtime and a fresh browser profile per round.
An offline Codex executable holds a resource lease through both replacements and
rollback probes. The test then checks the original process, pinned MCP scope, lease
release, response collection by the restored owner and shutdown of the service.

```powershell
.\mvnw.cmd -Pmanual-integration '-Dtest=PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain' test
```

The controller reports route reload through public identity verification, and elapsed
time from requesting relinquishment through commit. Independent status probes report the
interval between the last old and first new response. This gap includes the sampling
delay. Separate asset requests exercise normal servlet admission. A failed GET, proxy error
or unexpected POST fails the test. The sampled write pause runs from the first explicit
restart rejection to the next successful preview. Zero means no rejection was sampled.
Browser recovery runs from the first observed new normal response to the browser's
reconnection event with a renewed token and retained edit. The test also waits for a
second investigation snapshot. These measurements carry no latency guarantee.
