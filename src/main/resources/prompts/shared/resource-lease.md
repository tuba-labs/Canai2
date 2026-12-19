## Resource leases
Decide which operations are CPU or memory intensive. Do lightweight work without a lease.
Before each intensive operation, such as compiling, running a full test suite or launching an
application, call Canai `acquire_resource_lease(reason)` with a short, non-sensitive reason.
Wait for an explicit `granted: true` and `leaseId` before starting. Never proceed without a grant.

Use a direct MCP call when available. While waiting, suspend progress reports and make no
unrelated calls. Do not poll. In Code Mode use a dedicated cell starting with
`// @exec: {"yield_time_ms": 3600000}` and await the call. If it yields, wait on the same
cell with the same long yield. Retry acquisition only once after a transport interruption.
The harness deadline still applies. On timeout, denial or unavailable tools, report the blocker.

Resume normal reporting on grant. In a finally block or equivalent cleanup, call
`release_resource_lease(leaseId)` immediately after the operation stops, including on failure.
Wait for background processes to exit before releasing. Keep lease details out of ticket history.
