Let tests exercise Canai’s production workflow decisions offline without writing a board or starting a process for every case. Reuse existing fixtures and contracts.

- Model source operations through `GitMerges`, `GitBranchSync` and `GitTicketWorkspace`, and board synchronization through `BoardHistory`. Script ancestry, concurrent tip changes, conflicts, unavailable remotes and ambiguous publication outcomes.
- Provide in-memory ticket and child records, versions, snapshots, batch receipts and failure injection. Allow failures after registration but before acknowledgement. Introduce narrow interfaces only where concrete storage prevents substitution.
- Let tests control time, task dispatch and completion, agent replies and remote responses. Reuse `ManualDispatch` and `RecordingProvider` where applicable. Provide browser fetch and timer fixtures for disconnects, reconnects and lost acknowledgements.
- Isolate mutable state per fixture. Make calls observable and fail clearly on unexpected external work. Use no live services, credentials or agent tokens.
- Include focused examples and contract tests. A rejected Git push or a stale browser response could illustrate the failure controls. Compare representative fake behavior with real adapters using small temporary fixtures. Keep real Git checks in manual integration.

Preserve storage formats, locking, transaction boundaries and production behavior. Leave suite migration out of scope. Keep timing advisory.