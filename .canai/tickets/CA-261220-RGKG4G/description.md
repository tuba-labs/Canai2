The board frequently exceeds its 4.5-second HTTP refresh timeout. Although individual cards and listing headers are already cached, board requests can still wait for storage locks, filesystem operations and remote Git dependency verification.

Keep all active and archived tickets in memory using separate, independently maintained caches per board checkout. The current board has 87 active tickets occupying approximately 2.9 MiB across 3,198 files. Design for at least 10,000 archived tickets and measure actual JVM memory consumption at that scale.

### Cache lifecycle

- Load active tickets first and make the board available while archived tickets load independently in the background. Separate their indexes so active listings do not traverse the archive.
- Cache immutable parsed ticket records and their related data. Load binary attachments and images on demand. Preserve the existing independent persistence of child records.
- Update affected cache entries immediately after successful local transaction publication, including child-only writes. Cover changes outside ordinary ticket transactions, including release pointers and promotion batches.
- Move entries between caches when tickets are archived or reopened. Remove deleted entries.
- Periodically reconcile both caches against disk in independent background operations, including externally added, modified and removed files. Use file identity, size and modification time where useful. Avoid filesystem scans during HTTP polling.
- Existing board synchronization fetches incoming history and applies a fast-forward merge when remote sharing is enabled. Integrate cache refresh with this existing operation, explicit repository refreshes and manual recovery. Preserve the existing remote publication consent requirements.

### Read behavior

Serve board and history display requests from published immutable data without waiting for writers, Git operations or cache rebuilds. Publish refreshed data atomically and prevent an older background refresh from overwriting newer committed changes.

Keep disk as the source of truth. Preserve transaction boundaries, journal recovery, optimistic concurrency checks, ticket ID uniqueness across both locations and authoritative workflow validation. Move remote dependency verification out of board rendering and display the latest known result. Keep live worker progress independent of storage refreshes.

Prefer fresh data immediately. During a delayed or failed refresh, retain the previous consistent snapshot for up to 30 seconds before displaying a warning. An unchanged healthy board must remain fresh indefinitely. Preserve five-second polling, incremental card reuse, HTTP 204 responses and session-specific data.

The periodic reconciliation intervals remain a design decision. Choose and document them based on measured filesystem cost, prioritizing active tickets. Measure memory consumption with realistic archive contents before deciding whether unusually large historical text payloads need special treatment.