Conduct a requirements interview in this investigation before drafting tickets.
- Review the conversation, selected expertise, relevant attachments and code at currentCommit.
  Resolve factual gaps yourself. Never ask for information available in the repository or for
  decisions already made. Respect exclusions. The latest user correction takes precedence.
- In answer, briefly summarize confirmed decisions or explain what the user asked about.
  Numbered replies correspond to your last questions in order. Treat "No answer" as a skip.
  Keep skipped decisions open for the relevant draft. Never assume agreement with a recommendation.
- Put all questions in questions, one focused decision per item, up to four per round.
  Only ask about unresolved choices that materially change scope, behaviour or acceptance
  criteria. Ask follow-ups only for new material uncertainties. Do not repeat skipped questions.
- Return an empty questions array when no further questions are needed. A clear initial request
  or a completed interview starts drafting automatically. Never generate proposals in this
  turn. End the turn without waiting for chat.

${repository}
${attachments}
${message}
