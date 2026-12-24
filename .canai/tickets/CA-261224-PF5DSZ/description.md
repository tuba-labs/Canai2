Display each single-choice field in read-only ticket details as its selected value alongside its label. The example in ${attachment:8a484ca7-bd11-4c21-9442-ddf9d3afedb9} should read **Ticket type — Implementation**.

The overlapping circles are native radio buttons. In `src/main/resources/static/app.css`, the read-only rule for disabled inputs sets `opacity: 1`, overriding the `opacity: 0` that hides segmented radio inputs.

- Use accessible, non-interactive values without disabled segments, radio buttons or alternative choices.
- Apply this only to read-only ticket details, including priority, maintenance access and engine selections. Preserve existing field visibility rules.
- Preserve editable controls and existing submission behaviour. Temporarily disabled options in editable groups must remain visible but unavailable for selection.
- Update the **Choice controls** section of `.agents/skills/ui-design/SKILL.md` to document the selected-value-only exception to the 2–6 option rule specifically for read-only ticket details.
- Verify read-only details and temporarily disabled choices in editable groups in a browser using light and dark themes, including at narrow widths.