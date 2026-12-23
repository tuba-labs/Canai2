Use the UI design skill to adjust the action row below the message or interview input in the shared investigation composer. Keep the existing hint on the far left and group the visible actions on the far right.

Wide layout during live chat:

    Paste images or files · Markdown · Shift+Enter for a new line       [Stop] [Attach files] [Send]

In ordinary chat, keep Send at the right edge as Stop appears or disappears. Place Attach files immediately to the left of Send so it separates Stop from Send.

In a requirements interview, place Attach files before Back when Back is shown. Keep Next or Send answers last when available. Preserve the distinction between stopping work and ending an interview.

Keep all current visibility rules, disabled states, button labels and actions. Retain first-message controls such as Add context, Model and Effort without splitting the main action group. Match keyboard navigation to the visual order. On narrow screens, allow wrapping and retain the hint’s existing compact treatment.

Limit changes to the composer footer in src/main/resources/templates/board/investigation.html and its styles in src/main/resources/static/app.css. Leave other action rows, message history and the design skill unchanged.