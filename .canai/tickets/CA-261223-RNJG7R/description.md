## Purpose

Make it easier to define what a category means when applied to a ticket. Users should be able to discuss the intended behavior with AI, refine their instructions and review suggested changes without leaving the investigation.

## Category editor

Redesign Knowledge → Categories using the repository's ui-design skill. Keep the category navigation and provide a compact, consistently aligned editor with sufficient space for Markdown instructions.

- Replace the predefined color dropdown with the native HTML `<input type="color">` picker supporting arbitrary RGB colors. Retain a No color option.
- Preserve existing category colors and support their equivalent RGB values. Tickets using automatic colors must inherit the new values according to existing precedence rules. Leave the individual ticket color picker unchanged.
- Combine instructions and color into one form with a single **Save** button. Validate both against the current saved state before applying changes and preserve unsaved edits on conflicts.
- Remove **Clear field**. Saving empty instructions continues to remove them.
- Keep category deletion visually separate from everyday editing.
- Replace the inline category **Ask AI** assistant with a prominent **Write with AI** action. Leave repository skill assistance unchanged.

## Category investigation

Open a full investigation window for the selected category, preserving the category editor and its unsaved changes. Use an editable introductory message with supporting guidance such as “What do you mean when you use this category on a ticket?” Wait for the user to send the first message before invoking AI or creating a saved investigation.

Keep a clickable category label visible throughout the conversation, including after reopening it. Clicking the label opens a dialog showing the category's instructions, color and relevant associated information without losing the conversation or unsent message. Clearly distinguish unsaved drafts from persisted values.

Give the investigation relevant category context, including its instructions, color, aliases, associated tickets, permitted Product knowledge and Lessons, and potentially overlapping categories. Keep the category under review separate from the user's optional Expertise selection. Treat its existing instructions as material to evaluate. Respect existing privacy and Knowledge availability rules.

The AI should explore the intended meaning of the category, ask focused follow-up questions and refine recommendations through conversation. Instructions should work alongside other selected categories without assuming priority.

## Review and apply suggestions

Support structured recommendations for revised Markdown instructions, RGB color changes, merging with another category, deletion and compatible combinations. Allow the AI to recommend leaving the category unchanged when appropriate. Explain the reasoning and expected impact.

Present actionable suggestions within the investigation transcript. Users must be able to inspect, review and explicitly confirm changes directly inside the investigation. Keep AI execution read-only. Only confirmed application actions may modify category data.

- Show existing and proposed instructions and colors together for comparison.
- For merges, show both categories, affected content, the surviving name and resulting instructions and color. Preserve existing alias and conflict-resolution behavior.
- For deletion, disclose affected entries, aliases and ticket links. Retain existing safeguards for moving entries or explicitly confirming their permanent deletion.
- Allow compatible changes to be reviewed together, such as merging categories with revised instructions and a new color for the survivor.
- Keep unaccepted suggestions accessible from their original AI replies, following the investigation knowledge-review interaction. Users must be able to reopen and reconsider them after dismissal, subsequent messages or reloading the conversation without requesting another AI response.
- Revalidate affected records before applying changes. Require renewed review when relevant information has changed, and prevent duplicate application of completed actions.

Reuse existing category mutation and review safeguards while providing the complete review experience inside the investigation. Preserve ordinary investigation behavior, existing conversation history and Product knowledge suggestion handling.