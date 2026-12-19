A ticket that has finished designing may be waiting for an available implementation slot. Currently, these tickets appear to be actively implementing, which makes it difficult to understand what Canai is actually working on.

Tickets waiting for execution capacity should remain in the Running column but clearly indicate that they are queued.

**Requirements**

- Display `Waiting for implementation` when a ticket is ready for implementation but waiting for an available worker.
- Apply the same principle to other execution stages that can be queued.
- Hide progress bars and activity animations for queued tickets.
- Show actively executing tickets above queued tickets.
- Update the Running toggle to distinguish between active and queued tickets, e.g. `Running: 1 · Queued: 12`.
- Automatically update the presentation when a worker becomes available.
- Preserve existing behavior for tickets waiting for user input, retries or error resolution.

Determine execution activity from actual worker ownership and scheduling state. Avoid introducing additional persisted ticket statuses for presentation purposes.

**Testable goals**

- With write parallelism set to 1 and five tickets ready for implementation, exactly one appears active and four appear queued.
- When the active ticket finishes, the next eligible ticket automatically appears active.
- Changing parallelism updates the displayed counts as workers start or finish.
- Refreshing the board preserves the correct presentation.