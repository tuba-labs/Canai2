Use one append-only `ticket.jsonl` per ticket as the authoritative source of its complete textual state and history. This reduces filesystem overhead while preserving a replayable history.

## Event-sourced storage
- Record all ticket mutations as ordered, versioned events, including metadata, descriptions, designs, comments, goals, human and AI test results, interviews, activity intervals, timing and workflow history.
- Store complete prompt exchanges, including full prompt and response text, all associated metadata and the relationships between requests and responses.
- Preserve exact text, identifiers, timestamps, relationships and existing workflow semantics.
- Editing or deleting a comment leaves its earlier text in the append-only event history.
- Keep binary attachments and images outside the event file, with stable references and metadata inside it.
- Remove Canai’s 50 MiB limit only for ticket event files, including local and incoming Git validation. Retain existing limits for attachments and other files. Never split ticket history into continuation files.
- Preserve transaction boundaries, concurrency protection, archive and reopen behaviour, and recovery from interrupted writes.
- Preserve existing Git synchronization and private storage boundaries.

## Replay and caching
- Reconstruct ticket state by replaying committed events in order. Replay must be deterministic and must not invoke agents, publish changes or repeat other external actions.
- Maintain a disposable in-memory cache and update it incrementally after committed changes.
- Start without persistent snapshots. All ticket state must remain recoverable from the event files and referenced binaries alone.

## Offline migration
- Supply a documented script for the operator to run while Canai is stopped, before restarting the upgraded server. Leave production migration to the operator.
- Convert existing active and archived tickets, including locally stored ticket records, while retaining their existing storage boundaries.
- Import current state and available historical evidence without fabricating missing history.
- Preserve binary files byte-for-byte and verify their references.
- Make migration restartable and safe to rerun. Validate converted records before retiring the old layout and retain a recoverable backup.
- Document backup, migration, verification, restart and rollback procedures.

## Compatibility
- Update `AGENTS.md` and related documentation to replace the ticket persistence rules requiring independent child records and separate free-form text files with the new storage model.
- Preserve existing application behaviour and ticket-facing APIs.