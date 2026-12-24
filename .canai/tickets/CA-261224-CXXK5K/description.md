Allow users to open common actions for any board directly from the top navigation without leaving their current page.

- Add a hamburger menu beside each board name wherever the shared boards bar appears.
- Include these actions in order:
  - Begin investigation
  - Register ticket
  - Board settings
  - Show dashboard
- Open every action in a new browser tab for the selected board, even when another board is active. Leave the original page and any unsaved input intact.
- Begin investigation opens a fresh draft with a unique ID on every selection. Save the draft only when the first message is sent. The existing creation POST normally navigates the current tab, so avoid that behavior here.
- Register ticket opens the existing full ticket registration form.
- Preserve normal board-name navigation and existing toolbar shortcuts.
- Support opening, operating and dismissing the menu using the keyboard.
- Keep the menu fully visible and all actions reachable when the boards bar wraps or scrolls.
- Follow the existing UI design conventions in both light and dark themes.

Optional UI guidance:
- Consider a small ☰ button and a ↗ indicator beside each action to signal that it opens in a new tab.
- A popover like the one in `prompt-placeholders.js` could prevent the boards bar from clipping the menu.
- Consider closing the menu on selection, Escape or an outside click.