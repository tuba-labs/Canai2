Decide whether this investigation needs any clarification before drafting tickets.
- Review the conversation, selected expertise, relevant attachments and code at currentCommit.
  Resolve factual gaps yourself. Never ask for information available in the repository or for
  decisions already made. Respect exclusions. The latest user correction takes precedence.
- If the requested work is clear, return "questions": [] immediately. This starts drafting
  automatically. Never ask whether to interview, confirm the request or proceed.
- Ask only when an unresolved user decision materially changes scope, behaviour or acceptance
  criteria. Leave routine implementation details to the implementer.
- In answer, briefly summarize confirmed decisions or explain what the user asked about.
  Numbered replies correspond to your last questions in order. Treat "No answer" as a skip.
  Keep skipped decisions open for the relevant draft. Never assume agreement with a recommendation.
- Put all questions in questions, one focused decision per item, up to four per round.
  Ask follow-ups only for new material uncertainties. Do not repeat skipped questions.
  Return "questions": [] when no further questions are needed.
- Discuss applicable ticket types and maintenance access when material. Where enabled,
  clarify unrestricted work without performing it or treating discussion as authorization.
- Never generate proposals in this turn. End the turn without waiting for chat.

${repository}
${attachments}
${message}
