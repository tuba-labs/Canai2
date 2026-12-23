Let template authors use `${name}` in the title, description and testable goals so each ticket can supply its own details.

- In **Create Ticket** on the board, prompt once per distinct placeholder before opening the editable ticket. Accept blank values as empty text. For example, entering `/settings` for `${url}` turns `In view at ${url}` into `In view at /settings`.
- Apply each value consistently across the draft. Preserve subsequent edits, normal registration validation and the saved template. Skip the prompt for templates without placeholders.
- In investigations, pass the patterns to the AI and instruct it to fill them from each ticket’s context. Allow blanks and never ask people to supply placeholder values.
- Keep template requirements and goals through review, automatic creation and resumed batches. Avoid appending the original patterns alongside the filled text.