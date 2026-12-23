When the AI finishes normally while the user is composing a message, pressing **Send** or **Enter** should immediately send one follow-up in the same investigation without asking for confirmation.

- Skip the prompt only when the sole conversation change since the draft began is the same live chat attempt moving from `RUNNING` to `COMPLETED` before submission.
- Support text, files or both. Completion alone must leave the draft unsent.
- Keep live delivery while the attempt is running. Preserve existing safeguards for stopped, failed, retried or replaced attempts, other conversation changes and restricted workflows.
- Keep revision checks and delivery recovery intact. Retain rejected or unconfirmed drafts and their files for review. Never automatically replay or redirect an in-flight submission.