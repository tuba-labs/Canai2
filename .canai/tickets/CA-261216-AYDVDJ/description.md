Add a **Skip design** checkbox to the ticket registration form, to the right of **Mark ready**. Unchecked by default.

When enabled:

- Persist the choice on the ticket.
- Skip the design step entirely, including design hooks and the design engine availability check.
- Proceed directly to implementation when the ticket is ready.

Update the existing implementation prompt to instruct Codex to determine the implementation approach from the ticket context when `designDocument` is null.

Keep the existing workflow unchanged for tickets without this option enabled. Existing tickets default to design enabled.