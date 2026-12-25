---
name: ui-design
description: Use for all Canai UI changes, from board views and dialogs to settings.
---

Identify the user's task and the closest existing Canai view. Reuse its
interaction patterns, shared template fragments and the theme variables in
`src/main/resources/static/app.css`. Make the current state and next action
easy to find.

Match the closest view's typography, spacing, control sizes and visual density.
Add shadows, colors, borders or decorative containers only when they clarify
something, such as which fields belong together or which item is selected.

## Actions

Emphasize the primary action with `.primary-action`. Use
`.secondary-action` for alternatives such as **Cancel**. Reuse both styles
from `app.css`. Group related actions in the same order as in comparable views.
Use specific verbs like **Save changes**. Set destructive actions apart with
spacing and an explicit label like **Delete template**.

## Save buttons

Assess each independently saved block by its rendered height. Start at the
first editable fields and expand optional sections. If reaching the bottom
**Save** requires scrolling in any supported layout, even only on a phone,
put the same ordinary Save button above the first fields and below the last.
Keep both buttons even when the block spans several screens. Short blocks
keep one Save button at the bottom. Never use a sticky Save bar.

Keep consequential actions such as enabling uploads, starting releases,
approving changes and deleting records beside their confirmations. Leave
secondary actions where they are. Duplicate only the ordinary Save button.

Give both buttons identical labels, styling and enabled states. Submit the
same values for that block alone through the same validation, error handling
and progress flow. Preserve keyboard submission. While a save is pending,
prevent repeat submissions from either button or the keyboard.

## Dialogs

Use `aria-labelledby` to make the visible title the dialog's accessible
name. Focus the first field for input or the heading when users need to read
instructions first. Let Escape dismiss the dialog when safe. On close, return
focus to the opener or a logical next control if the opener is gone.

For destructive confirmations, name the affected item, explain what will
happen and focus the safe choice first, usually **Cancel**.

## Forms and validation

Check both browser and server validation. After either fails, keep entered
values, open any sections containing invalid fields and focus the first
invalid field. Show how to fix each error beside its field and link the
message to the field with `aria-describedby`.

## Responsive layouts

When space gets tight, wrap labels and action groups before they clip. Stack
columns when controls become hard to use. Keep important actions reachable
without sideways scrolling. For wide tables and code blocks, put
`overflow-x: auto` on a width-constrained wrapper so only that content
scrolls horizontally.

## Choice controls

- Use checkboxes for independent flags and multiple selections.
- For a single choice, consider the task, available space and label length.
  Never choose by option count alone. Keep the control type stable as options change.
- Prefer native dropdowns when the selected value matters most. This includes
  ordinary form fields, interview answers, compact layouts and filters with
  variable or potentially long options.
- Choose segmented radios when seeing alternatives together helps people
  switch views frequently or compare short, meaningful options. Dashboard
  period and the board's **All / RC / Non-RC** filter are examples. Prefer a
  dropdown if segments wrap awkwardly, take disproportionate space or
  distract from surrounding content.
- In read-only ticket details, pair each label with only its selected value
  as accessible, non-interactive text.
- For a `.segments` group, wrap each native `<input type="radio">` in a label
  and give the radios the same `name`. Keep temporarily disabled options
  visible and unselectable. Support Tab, arrow keys and Space.
- Preserve accessible labels for controls and groups, submitted names and
  values, defaults, disabled states, validation and when filtering or saving
  runs. Keep selection and keyboard focus on refresh while the choice remains
  available.
- Give every visible segment in a radio group the same width and height,
  including selected and disabled options. Size each group independently for
  its longest label. On narrow screens, let labels wrap and segments wrap
  or stack. Keep dimensions equal across rows without clipping or scrolling
  inside the group. See the Dashboard Harness filter
  (`board/dashboard.html`, `dashboard-filters.js`) and ticket statistics
  (`fragments/ticket-statistics.html`) for dynamic and static groups.

## Tabbed pages

Use App settings (`templates/settings.html`) as the reference for Board
settings, tickets and release candidates. One `.settings-shell` draws the
outer border around both the tab strip and its content. Put `.settings-tabs`
first inside the shell, followed by the `.settings-pane` panels. Keep the
heading and page actions outside. Give the panels and their forms no second
frame or gap below the tabs. Use dividers between sections within a panel.
For a new ticket without tabs, keep the single frame around the form.

## Settings

Use a compact JetBrains layout for settings. Group and order settings by task
in named sections. Use subtle dividers and avoid cards. Regroup existing
settings as needed. Align labels on the left and controls on the right in two
columns, with consistent widths, heights and spacing. Put descriptions directly
below their settings.

## Color pickers

When a color picker has a **No color** checkbox, leave the swatch and color
value blank while checked, including on initial load. Keep the picker usable.
Choosing a color clears the checkbox. Unchecking it restores the current color.

## Page layout and navigation

Center width-constrained pages horizontally as one column, including headings,
notices, validation errors, forms, feedback and actions. Keep global navigation
full width. Preserve page gutters, usable widths and the alignment of text and
controls within the column. On narrow screens use the available width.

For **Back to board**, use the `boardBackLink` fragment in
`src/main/resources/templates/layout.html`. Place it inside the page container
before the heading or other content. Align it with the left edge of that page's
content, which varies with the centered column's width. The text link shows a
left arrow and the board name and returns to that board's `/r/{id}/` page.

## Progress indicators

Choose by navigation safety at each stage. Check what the server persists
and what a user can recover after reopening the page.

- Modal progress is mandatory whenever leaving could interrupt work, lose a
  meaningful result or leave a submission unconfirmed. Cover session checks
  through the final response, including reading streams and preparing downloads.
  Use guarded forms in `restart-forms.js` or `mutate` in `restart.js`.
- Switch from modal to inline progress only after the server confirms background
  execution that continues independently and has a recoverable result. See
  `investigation-post.js` and `investigation-creation.js`. A pending approval
  needs a modal. An accepted order can show registered counts inline.
- For disposable requests such as filtering, history and display refreshes,
  use delayed lightweight global progress (`beginRequest` or `withProgress`
  in `request-progress.js`). Keep fast reads and background polling quiet.
- Show one indicator per operation. For streams, use `beginModal` or lock an
  existing dialog as in `ticket-rewrite.js` and pass `localProgress: true`.
  Block navigation, Escape, backdrop dismissal and duplicate submissions while
  busy. Keep explicit cancellation available where supported.
- Give the dialog and native green `<progress>` accessible names. Keep a
  descriptive wrapping `role="status"` outside inert forms. Use the full width,
  0.8rem height and theme colors in `app.css`. Respect reduced motion.
  Omit `value` without a reliable estimate, as in “Comparing categories…”.
  Preserve reported percentages and counts against known totals.
- Clear busy state and restore controls and focus on success, failure, explicit
  cancellation or confirmed handoff. Explain how to check an uncertain result.
  Never automatically replay an interrupted write.

## Check the affected flow

- Check Save placement in a browser at desktop and phone widths in both
  themes, including expanded sections. Verify the button count per block,
  compare labels and styling and reach each button without horizontal
  scrolling. Check that confirmations and secondary actions stay in place.
- Try each Save button and keyboard submission with valid and invalid input.
  Inspect the submitted values and verify edits in other blocks stay unsaved.
  Compare validation, error feedback and progress. Check both buttons while
  disabled, during a slow save and after recovery. Verify only one save
  occurs even if you try the other button while waiting. Run relevant
  controller tests for changed templates.
- Switch through every tab, including empty panels. At desktop and phone
  widths, check that the top border runs above the tabs and the side borders
  continue down the active panel. Compare the corners and spacing with App
  settings in both themes.
- Walk through the task in a browser in light and dark themes. Try a narrow
  screen and long text. Compare segment widths and heights within each radio
  group, including across rows. Verify they stay equal after selection,
  disabling and refresh. Check that all labels, selection and focus rings
  stay visible without clipping or scrolling within the group.
- Tab into and out of the group, use arrow keys and Space to choose, then
  refresh the options and repeat. Check focus, selection and disabled choices.
  Inspect the submitted data for the expected single name and value, including
  the default after reset. Verify when the filter runs or the change is saved.
- Exercise relevant empty, loading and error states. Check that the user can
  recover and finish the task once controls and focus return.
