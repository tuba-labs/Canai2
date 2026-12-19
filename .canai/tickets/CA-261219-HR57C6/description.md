Help users answer interview questions without routinely needing a separate AI conversation.

Update the workflow prompt instructions so that an agent requesting human input explains the decision, presents meaningful alternatives where applicable, and recommends an option with concise reasoning when sufficient evidence exists. When the decision depends on an unknown user preference, explain that dependency without inventing a recommendation.

Keep each question independently understandable and answerable. Preserve the current questions response contract, ordered interview rounds, Markdown presentation and answer submission behaviour. Include recommendations within the existing question text to avoid unnecessary persistence or contract changes.

Apply the guidance consistently to workflow prompts that support blocking questions. Respect existing prompt inheritance and override behaviour. This enhancement must use the original workflow invocation and leave the final decision with the user.