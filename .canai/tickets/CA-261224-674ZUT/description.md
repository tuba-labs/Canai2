Give every option within a segmented radio group the same width and height throughout Canai so all choices have equal visual weight.

- Under **Choice controls** in `.agents/skills/ui-design/SKILL.md`, make equal sizing mandatory within each group. Add this check to the skill’s browser verification checklist.
- Enforce the rule through the shared `.segments` styles in `src/main/resources/static/app.css`. Review and correct all existing uses, including page-specific overrides, static templates and dynamically generated groups.
- Size each group independently to accommodate its longest label. Keep selected, unselected and disabled options the same size regardless of label length.
- On narrow screens, allow labels to wrap and segments to wrap or stack. Preserve equal dimensions across rows and keep every label fully readable without clipping or internal scrolling.
- Preserve existing control selection rules, accessible labels, keyboard navigation, visible focus, disabled states, submitted values and filtering or saving behaviour.
- Preserve the exception for read-only ticket details, which display only the selected value as non-interactive text.
- Verify affected views in a browser using light and dark themes, wide and narrow screens, and long labels.