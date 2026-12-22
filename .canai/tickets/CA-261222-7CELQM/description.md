## Purpose

Allow users to participate in an investigation while the AI is working. Seeing what the AI is investigating often reminds the user of relevant information or reveals an assumption they can correct. Users should be able to contribute immediately without stopping the investigation or waiting for its final answer.

## Live conversation

Keep the existing message composer and Send action available alongside Stop during an active investigation. Support text, attachments and combinations of both using the same validation and attachment handling as ordinary messages.

Deliver new messages to the active AI turn. Users can provide additional context, correct assumptions, redirect the investigation and ask relevant questions. The AI should respond briefly in the conversation while continuing its work and incorporate relevant information into its consolidated final answer.

Keep the investigation focused on its original purpose. When a user asks an unrelated question, briefly suggest handling it in a separate investigation and continue the current work. Users can already run independent investigations concurrently. Avoid additional AI calls or dedicated infrastructure for unrelated conversations.

## Progress visibility

Provide meaningful progress updates that explain what is being examined, preliminary findings, relevant assumptions and intended next steps. Give users enough information to recognize when they can contribute useful context.

Retain these updates in an expandable chronological history associated with the investigation. Keep the conversation readable when the history is collapsed. Preserve user messages, conversational AI replies and the final answer as distinct entries. Keep private reasoning, raw tool output and credentials out of progress history.

## Integration and reliability

The existing investigation interface and service reject additional messages while a worker is running. Extend this behavior with a dedicated way to deliver input to the active attempt while retaining protection against concurrent independent turns.

Use the existing Codex app-server connection and its [turn/steer capability](https://learn.chatgpt.com/docs/app-server#steer-an-active-turn). Preserve the active investigation's identity, repository context, engine selection and read-only permissions. Ensure newly uploaded attachments are accessible to the running AI and remain available through ordinary investigation history and subsequent ticket drafting.

Keep conversational replies and progress separate from the validated final response. Persist accepted contributions and their ordering so reconnecting, reopening and subsequent discussions retain the relevant context.

Handle completion, cancellation, retries, stale browser windows and unavailable steering support safely. Clearly distinguish accepted, rejected and unconfirmed delivery. Preserve unsent text and attachments for review and never automatically replay uncertain submissions or redirect them to another attempt.

Preserve existing interview, ticket creation, context compaction and YOLO authorization safeguards. Live conversation must never bypass their workflow restrictions.