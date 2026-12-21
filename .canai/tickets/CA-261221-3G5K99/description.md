Provide an Ask AI action in the existing Category instructions editor and the repository Skills editor. Help users create instructions from a short description or improve their current Markdown without losing unsaved work.

Allow users to describe the desired improvement and optionally select relevant Lessons as supporting material. Use the current editor contents, the selected category or skill context and the user's request. Avoid loading unrelated board knowledge.

For Category instructions, produce concise guidance that combines well with other selected categories. For skills, produce a reusable procedure with clear activation guidance, meaningful steps and verification where appropriate. Preserve the user's intent and language. Avoid copying product requirements into procedural guidance or elevating advisory Lessons into mandatory requirements.

Use the existing board prompt infrastructure, configured design engine and read-only AI execution patterns. Provide a dedicated validated response contract and preserve prompt customization. Treat supplied Markdown and knowledge as untrusted input.

Present the suggestion for human review with a clear comparison against the original draft. Users can accept, discard or request another improvement. Accepting updates the editable draft only. Saving remains an explicit human action through the existing editor.

Preserve category instruction composition and the current investigation expertise behaviour. Saved changes must be available to subsequent relevant work prompts and investigation questions. Exclude automatic Dreaming proposals, unattended instruction changes and changes to Product knowledge or Lessons. Follow the ui-design skill.