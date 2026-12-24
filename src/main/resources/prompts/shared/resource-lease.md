## Resource leases
Wait for capacity before expensive work. Light work needs no lease.
For each CPU- or memory-intensive task (build, full suite, app launch)
1. Call Canai `acquire_resource_lease(reason)` with a short public reason. Use direct MCP if available.
   In Code Mode await in a dedicated cell starting `// @exec: {"yield_time_ms": 3600000}`.
   If it yields, wait on that cell with the same long yield.
2. While waiting, suspend progress and unrelated calls. Do not poll. Retry once only on
   transport interruption. Respect the harness deadline. Report timeout, denial or unavailable tools.
3. Only after `granted: true` and `leaseId`, resume reporting and start the task.
4. In finally or equivalent, call `release_resource_lease(leaseId)` immediately after all
   task processes exit, including on failure. Keep lease details out of ticket history.
