The investigation found 11,157 individual knowledge usage observation files across 130 exchanges in two days. Their combined content occupied only 4.22 MB, but the file count creates unnecessary filesystem and Git overhead.

Consolidate usage observations into one file per stable category identity, rolling over to additional files as needed to keep each within the board's 50 MiB synchronization limit. Keep Product knowledge and Lesson content independently editable and preserve MCP access and existing knowledge version history.

Use the knowledge snapshot associated with each exchange to determine historical category membership. Define deterministic handling of multi-category entries, uncategorized entries and categories that have since been renamed, merged or removed. Preserve each observation's identity and ensure it contributes exactly once to existing statistics.

Retain the distinction between supplied, used, omitted, unknown and independently discovered knowledge. Preserve each observation's ticket, exchange, workflow, engine, timestamps and entry-version associations. Support completion of pending observations and idempotent retries.

Provide a recoverable migration from existing observation files. Verify migrated records before removing the superseded files. Prevent data loss and duplication during concurrent writes and interrupted updates.

Preserve existing dashboards, comparisons and knowledge review behavior. Document the storage format and recovery procedure.