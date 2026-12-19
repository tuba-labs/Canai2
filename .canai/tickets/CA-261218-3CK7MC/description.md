Extend the board MCP service with read-only access to relevant ticket history. Support tools equivalent to search_tickets, get_ticket, get_ticket_design, get_ticket_comments, get_ticket_tests and get_ticket_history.

Allow searches across active and archived tickets by text, category and status. Return concise results with full ticket IDs so agents can follow the originating ticket of a Product knowledge entry or Lesson and investigate previous decisions. Load detailed content on demand through the existing ticket repositories and consistent read boundaries.

Include descriptions, goals, available design decisions, interview answers, human feedback, test iterations, transitions and relevant merge evidence. Distinguish completed work from cancellations, reverts and archived failures. A Done status alone must not imply that a feature was delivered.

Treat historical ticket content as evidence. Exclude raw prompt exchanges, harness logs, credentials, private investigation conversations and unrestricted attachment contents. Keep tools read-only and isolated to the connected board.

Depends on CA-261218-B36BPE.