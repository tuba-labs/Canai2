## Delete a To do ticket

Offer **Delete ticket…** on saved `TODO` cards and ticket pages, including release-candidate drafts. Open a confirmation naming the ticket and explaining that deletion removes its attachments and history from the board. Check Git when confirmation opens, keeping board loads independent of per-card Git calls. **Keep ticket** dismisses the confirmation. **Delete ticket** posts the session `FormToken` and displayed version to `/r/{id}/tickets/{ticketId}/delete`. Success returns to the board.

## Eligibility and storage

- Resolve the branch with `TicketBranchName.forTicket`. A blank stored name maps to `canai/{full-id}`. A configured suffix alone permits deletion. Use a read-only Git probe for ticket-owned heads in the board checkout, the ticket workspace and the authenticated board remote. Include earlier valid suffixes for the same full ID so renaming a draft cannot bypass the check. Treat an unfinished workspace reservation under `refs/canai/bases/` as work in progress. Release source and target branches are shared board refs.
- On POST, reload the ticket under its existing lock. Require `TODO`, the exact submitted version, a free worker lease and a fresh branch check. Either Ready value qualifies. Serialize release-draft deletion with release start using the existing release lock order. A conflict or inconclusive Git lookup keeps the ticket intact and gives the user the reason.
- Add a whole-ticket operation to `TicketTransactions` using the existing `TicketWrite.delete()` journal. Move the validated `.canai/tickets/{id}` directory with all children in one operation. On commit, evict its `TicketLocations` entry and cached header. Board and worker scans must tolerate an ID disappearing between listing and lookup.

## Integration and verification

`CA-261216-22CTHE` also affects board-card rendering. Gate the delete link on the ticket’s persisted `TODO` status inside the shared fragment so either change can merge first. Design baseline `53139d2`.

Verify that deletion lowers the To do count, leaves the archive empty for that ID and makes ticket and attachment URLs return 404 after reload. Cover cancel, invalid token, stale version, worker and release-start races, local-only and remote-only branches, and Git lookup failure. Use MockMvc and repository fixtures for the unit suite, plus targeted `GitTicketWorkspaceIT` and `TicketFilesystemIT` methods for real refs and interrupted deletion. Tests unrun. Design only.