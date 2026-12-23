Let users run an ordered list of subtasks as one implementation ticket, keep successful work after failures and merge the verified result once.

**Registration and progress**
- Accept shared plain-language instructions and an explicit ordered list typed or pasted by the user. Short entries such as unit names are enough when the shared instructions explain the work.
- When this type is selected, **Create with AI** closes registration without submitting it and opens an investigation. Show a predefined opening question asking what to do and how to discover subtasks. Send the question and reply together on the first AI call.
- Let the investigation discover the ordered items and propose one editable parent ticket. Support lists on the scale of 30,000 items with one board card showing progress and the current item.
- Show each subtask’s status, attempts, failure details and commits. Distinguish completed, skipped and unattempted items in the final report.

**Execution**
- Run sequentially in one workspace on one branch, using at most one worker slot. Each item builds on the previous successful commit.
- Let the AI choose how many items to handle per invocation without a fixed maximum. Run focused checks and save a separate commit and durable checkpoint per successful item, even within a batch. Resume without repeating completed items.
- Explain the accumulated changes in the prompt. Let the AI automatically identify affected items, make corrective commits and repeat relevant checks when earlier work proves wrong.

**Failure and completion**
- On an unresolved subtask failure, release the slot and show **Needs input** with evidence, **Ask AI** and five choices. Ask only when a failure occurs.
- **Retry** retries once. **Skip subtask** skips only this item. Show the choices again on the next failure after either action.
- **Skip all failing subtasks after N retries** applies to the current and remaining items, counting retries separately per item. Preserve the choice across restarts.
- **Cancel all** is a single action that cancels the parent through normal cleanup without merging. **Stop here and merge** ends the remaining work and starts final verification of completed changes.
- Keep incomplete edits out of subsequent commits and the merge. Verify the combined result against current testing and automatically merge successful changes once, even with skips. Preserve individual commits and existing verification safeguards.