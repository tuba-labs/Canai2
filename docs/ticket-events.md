# Ticket events

Each ticket directory has one authoritative UTF-8 ticket.jsonl and Git attributes.
Each line records version 1, a sequence starting at one, the ticket ID, operation,
logical writes, removals and binary references. Apply removals before writes.
Names like ticket.yml are codec keys inside JSON. Earlier comments, prompt text
and binary versions remain in history after replacement or removal. Protect the
entire history. No persistent snapshots or continuation files are needed. External
hosting limits can still prevent pushing a large file.

## Upgrade an existing registration

1. Finish synchronization and the original source-to-board import with the old
   release. Stop Canai and other writers on all replicas. Recover pending writes
   and leases first. Coordinate a single conversion per shared Git history.
2. Make a private offline copy of the whole registration including hidden files,
   Git metadata, board, .board-yolo and .board-logs. Record both Git heads and
   keep the previous package. Allow space for a second copy. Use a local
   filesystem supporting directory renames. Never commit backups.
3. With Java 21 and PowerShell, use the upgraded executable jar. From the
   upgraded source tree run these commands once per registration. Supply
   the independent board checkout, never the source checkout.

   ```powershell
   $board = 'D:\canai\boards\example\board'
   $jar = 'D:\packages\Canai-1.0-SNAPSHOT.jar'
   .\scripts\migrate-tickets.ps1 migrate $board $jar
   .\scripts\migrate-tickets.ps1 verify $board $jar
   ```

   Check exit code zero after each command. This runs only the offline converter.
   Each ticket becomes one import of existing records including recorded history.
   Older Git commits remain available in Git. The converter compares replay with
   the source, reads typed records and compares payload bytes before moving any
   live collection. It covers board tickets and monthly archives, private active
   tickets, local maintenance archives and accepted YOLO archives. Dependency
   receipts and run directories stay in place.
4. The sibling .board-ticket-backup directory holds the original collections
   under original, mirroring registration paths. Leave its complete marker in
   place. After an interruption keep Canai stopped, correct any reported issue
   using the offline copy and repeat migrate and verify. Completed collections
   are checked again without appending another event.
5. Compare IDs and archive months with the backup. Review Git changes in both
   checkouts and confirm no private records entered board. Restart the upgraded
   server, inspect Problems and check a ticket, exchange, attachment and archive
   before resuming edits. Let normal synchronization checkpoint the conversion.
   Keep other replicas stopped until their shared history is reconciled and
   private records are migrated.

## Rollback

Stop all writers. Preserve the current registration separately, including edits
since conversion. Before restarting the old package run

```powershell
.\scripts\migrate-tickets.ps1 rollback $board $jar
```

This moves converted collections aside under .board-ticket-backup and returns
originals to their exact locations. Check against the offline copy. Reconcile
later edits separately before resuming work. If Git advanced, coordinate a
restoring commit across replicas. Never force push. If the backup is unavailable
restore the entire offline registration before restarting the previous server.

## Interrupted publication

Stop writers and preserve copies of the ticket and its .ticket-work/ID journal
under .canai or the private root. A pending journal blocks the ticket. Without
plan.yml only staging occurred. A committed marker means publication finished.
Otherwise inspect source, destination, offset, payloads and receipt in the plan.
Compare bytes after the offset with staged event.jsonl. To undo an incomplete
publication, reverse any directory move or receipt publication, truncate
ticket.jsonl to the recorded byte offset and move only newly introduced payloads
aside. For creation with offset zero move the new directory aside. For whole-ticket
deletion restore old to the source. Verify the preserved prefix ends on a complete
LF-terminated event. If uncertain, compare the backup and Git first. Move reviewed
journals outside the checkout, verify and restart or refresh board indexes.
