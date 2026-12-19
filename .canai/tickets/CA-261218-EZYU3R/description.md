Move persistent ticket storage from the source checkout into the dedicated canai-board checkout. Adapt BoardTicketManager and TicketGitRepoStorage while retaining the existing ticket document formats, typed child repositories, locks, version checks, activity tracking and transaction journal.

Migrate existing active and completed tickets, including comments, attachments, designs, interviews, goals, test responses, prompt exchanges, memory associations, transitions, merge records and release membership. Preserve identifiers, timestamps, exact text and upload bytes. Make migration recoverable and repeatable, with explicit conflict reporting and protection against losing either copy.

Separate the location used for ticket data and attachment resolution from the source repository used for Git operations. Update design, implementation, resume, rewrite and feedback handling so that attachments remain readable. Preserve the current separation between scheduled design and implementation runs.

Keep private transaction journals and execution leases excluded from Git. Update the repository engineering guidance to describe the new ownership of ticket storage.

Depends on CA-261218-NNRK65.