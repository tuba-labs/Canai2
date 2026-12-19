Let users ask for advice directly beside a blocking interview question or ticket error. Keep the conversation within the ticket so the user can understand the issue and make a decision without navigating to a separate investigation.

Add an Ask AI action to individual interview questions and relevant error panels, including invalid replies, execution failures, build conflicts and failed cleanup. Open a compact conversation associated with that specific question or failure. Support an initial request for an explanation or recommendation and free-form follow-up questions.

Display the conversation history, running state, available progress and Markdown answers using the existing investigation presentation patterns where practical. Preserve unsaved interview answers while using advice. Restore the relevant conversation when reopening the ticket.

Keep human decisions explicit. Sending a message to the adviser must never submit an interview answer or trigger a workflow action. Existing Save answer, Skip question, Retry, Rework and cancellation controls retain their current behaviour.

Handle unavailable engines, failed advice requests and blockers that change while a response is being generated. Keep previous advice associated with its original context and prevent it from appearing as advice for a newer failure or question.

Follow the ui-design skill. Keep the ticket layout compact, with the primary explanation and normal recovery controls usable when the conversation is closed. No standalone investigation should be created or added to the board.

Depends on CA-261219-8RGNUM, CA-261219-EWJULH.