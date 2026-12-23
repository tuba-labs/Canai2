Let users request one editable Sequential subtasks ticket directly in a new, ongoing or resumed board Investigation, using the discussion already in context. They should not have to start a special chat, switch ticket type or move lines between fields.

## Proposals and validation

- The ticket model and editor already support `SEQUENTIAL`, but the advertised `stage_ticket_drafts` schema rejects it before staging. Extend the contract in `src/main/resources/prompts/contracts/ticket-drafts.json` to accept `work.type = SEQUENTIAL` with empty `work.scope` and `work.resource`.
- Update the tool guidance and assembled prompts for ordinary chat, follow-ups and reviewed Create tickets requests. Distinguish one parent with ordered work from a breakdown into independent tickets and from an ordinary Implementation ticket that mentions subtasks. Respect the requested type. Never silently substitute an Implementation draft or encode the sequence as ticket dependencies.
- Reuse `SubtaskList`. In the draft description, put shared instructions before the exact heading `## Ordered subtasks`, followed by one item per line in the requested order.
- In `ProposalSession`, validate explicit sequential proposals independently of the special first-turn Create with AI discovery check. If the shared instructions or heading are missing or the list is empty, explain what to correct and allow resubmission without staging a partial proposal.

## Editing and registration

- Template application and optional automated draft editing must not drop, add or reorder subtasks. Keep extra template requirements in the shared description. Retain the valid draft if a rewrite fails.
- Preserve the ordered list through reload and promotion, along with goals, attachments, categories, engine choices and explicitly requested prerequisites.
- Show the native type on the suggestion card. Edit ticket must open with Sequential subtasks selected and Description and Ordered subtasks separately populated and editable.
- Reuse the native registration flow. Both direct registration and registration after edits must create one parent with its own ordered work and normal sequential progress.
- Preserve existing Create with AI discovery, other ticket types, template constraints and review permissions. Staging alone must never register a ticket or start work. Leave automatic backlog operations and the sequential execution engine unchanged.

## Verification

Exercise the actual advertised MCP schema, rendered prompt variants and an Investigation with prior messages. Extend the existing contract and controller fixtures, including the dedicated discovery case. Check both registration paths and the saved subtask state. Use the prompting skill for guidance changes and the UI design skill for any view changes.