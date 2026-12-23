Extend `.agents/skills/ui-design/SKILL.md` so contributors can make consistent design decisions across new and existing Canai views. Keep the additions concise and limited to these five areas:

- **Visual consistency:** Reuse the typography, spacing, control sizes and visual density of the most comparable Canai view. Introduce new shadows, colours, borders or decorative containers only when they serve a clear purpose.
- **Action hierarchy:** Make the primary action obvious. Group related actions in a predictable order, use specific verbs and visually distinguish destructive actions. Reuse `.primary-action` and `.secondary-action` from `app.css`.
- **Dialogs:** Give dialogs an accessible title and choose initial focus deliberately. Allow Escape to dismiss them when safe and restore focus to a logical destination on close. For destructive confirmations, name the target, explain the consequences and focus the safe choice first.
- **Forms and validation:** Preserve entered values after validation fails. Reveal hidden sections containing invalid fields, associate each error with its field and explain how to correct it. Check both browser-side and server-side validation.
- **Responsive layouts:** Explain when to wrap or stack content so important actions remain reachable on narrow screens. Let wide tables and code blocks scroll horizontally without making the whole page scroll sideways.

Preserve the skill’s name, scope, existing rules and verification guidance. Leave live updates and additional Canai-specific safeguards outside this change.

Change only the skill document. Leave existing views and application behaviour unchanged.