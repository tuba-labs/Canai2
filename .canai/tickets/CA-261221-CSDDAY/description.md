Help users resolve meaningful requirements gaps while the investigation is still fresh, reducing interruptions during design and implementation.

## Proposed experience

Extend the existing Create tickets flow with an optional requirements interview. Preserve the choice between one ticket and a breakdown, along with any additional instructions.

The AI reviews the conversation, relevant repository code, attachments and selected investigation expertise. It identifies unresolved decisions that could materially affect scope, behaviour or acceptance criteria.

Conduct the interview directly in the existing investigation conversation.

- Ask up to four focused questions per round. Avoid questions already answered or resolvable by inspecting the repository.
- Explain why each decision matters, describe meaningful alternatives and their trade-offs, and recommend an option when supported by evidence.
- Accept conversational answers, corrections and requests for further explanation. Ask follow-up questions only when new material uncertainties emerge.
- Allow the user to choose Draft now at any point. Carry unresolved questions into the relevant ticket descriptions without inventing decisions.
- When the requirements are sufficiently clear, offer to generate the ticket suggestions for human review.

## Integration and constraints

Keep the interview within the read-only investigation. Reuse the existing conversation history, progress reporting, retry handling and blocking-question guidance. Preserve the selected expertise throughout the conversation while allowing ticket generation to choose relevant categories independently for each proposal.

Interview exchanges must contribute to the conversation used for subsequent ticket generation. Preserve the existing independent fork for generating proposals and the validated ticket proposal contract. Ensure the original ticket mode and additional instructions survive the interview.

Keep the existing ticket review, editing and explicit registration process. Answering interview questions must never register tickets or start work. Retain the existing Needs input workflow for decisions discovered after registration.

## Open decisions

- Should Suggest tickets automatically assess requirements and start an interview only when meaningful gaps exist, or should the dialog offer a separate Interview first action? Automatic assessment is the current recommendation, provided clear requests can proceed without unnecessary questions.
- Should users be able to skip individual questions as well as end the interview early? The recommendation is to allow both and preserve unresolved questions.
- Should the standalone Create Ticket form eventually support interviews? The proposed initial scope is investigation-based ticket creation. Confirm any expansion separately.