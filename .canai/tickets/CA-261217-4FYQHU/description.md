Have Codex propose reusable memories as part of its normal implementation response. No separate AI review step or additional AI invocation.

### Implementation

- Update both implementation and implementation-resume prompts and their structured response contracts.
- Support proposed new memories and updates to existing memories.
- Encourage useful architectural knowledge, conventions, recurring pitfalls and discoveries that benefit future tickets.
- Avoid duplicates and ticket-specific information with no lasting value.
- Return an empty proposal list when nothing useful was discovered.

### Human approval

- Display proposals directly on the ticket during Manual test.
- Allow humans to accept, edit before accepting, or reject individual proposals.
- Only accepted proposals become available to future AI runs.
- Reuse the existing memory proposal infrastructure and review interface where practical.
- Unreviewed proposals must never block ticket processing or releases.

### History and tracking

- Permanently retain accepted and rejected proposals.
- Record the originating ticket, original proposal, final accepted content, decision and timestamp.
- Add a History tab to Memories.
- Display **Reviewed memories** on Manual test tickets, showing reviewed versus total proposals.
- Reviewed means accepted plus rejected.
- Prevent duplicate proposals following retries or interrupted execution.
- Preserve history when tickets are archived.

### Verification

- Maintain compatibility with previously recorded implementation responses.
- Add automated tests covering the complete proposal lifecycle.
- Add representative pending, accepted and rejected proposals to the demo board.



memories are supposed to be things that a future impl care about that might not be discovered just by reading code. IE a rule that says "All tikets shoudl have an owner" is pretty useless as that can be learned by just looking at db schema, but a memory that says "All characters need to have a spawn, death, and happy asset pack sound" is not