Extend the existing Product knowledge cache to cover Lessons, categories, proposals, review history and current knowledge snapshots. Follow the immutable snapshot approach used by the ticket display cache.

Opening the Lessons page currently reconstructs the entire Lesson collection twice, once for categories and once for the list. Review queues, review history and current knowledge snapshots also repeatedly read persisted records. These costs grow with board history.

Maintain one shared cache per board checkout. Load it when opening the board, serve ordinary reads from memory and publish updated immutable snapshots after successful writes. Canai controls normal writes and incoming Git changes, so periodic filesystem scans and filesystem watchers are unnecessary.

Integrate cache updates with existing entry edits, category changes, Lesson mutations, proposal submissions, review decisions, knowledge publication and interrupted publication recovery. Preserve existing locking order, revision validation, publication boundaries and storage formats. Ensure manual Lesson edits and deletions continue to apply only to their matching published revision.

Rebuild the cache after incoming board Git changes, explicit refresh and ownership transfer. A failed rebuild must remain detectable and retryable even when Git has already advanced and no further incoming changes occur. Avoid exposing partially rebuilt snapshots.

Reuse the current KnowledgeVersion while its inputs remain unchanged. Preserve historical knowledge revisions on disk and existing revision-pinned prompt and MCP behaviour. Pending and rejected proposals must remain excluded from approved knowledge.

Keep the change focused on knowledge persistence and read performance. Preserve existing user-facing behaviour and ticket cache behaviour. Verify the improvement with deterministic tests that detect repeated filesystem reads rather than relying solely on elapsed time.