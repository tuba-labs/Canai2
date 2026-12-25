# Save action audit

Use the [UI design skill](../.agents/skills/ui-design/SKILL.md) for the placement rule.
Check each form in portrait and landscape. Subtract menus and sticky tabs that
remain visible while the fields scroll.

The initial audit covered 79 HTML resources, including shared fragments, and 122 scripts.
It traced 145 form declarations, controls owned by other forms, conditional labels
and actions created or changed by JavaScript. One shared template can render multiple
independent editors.

## Blocks that need both buttons

The table gives example distances in CSS pixels from the top of the first editable
control to the bottom of Save. Measurements used the isolated UI demo in Chrome,
in dark and light themes. The compact phone had 568 pixels of height, with 472
available on pages that scroll below the board menu. On desktop, the board menu
and pinned settings tabs left 696 pixels. The measurements describe the layouts
seen during the audit. Avoid using them as breakpoints.

| Block | 1366 × 768 | 390 × 844 | 320 × 568 | State to check |
| --- | ---: | ---: | ---: | --- |
| App defaults | 1454 | 1903 | 1903 | Scheduling and suggested engines |
| App cache intervals | 505 | 631 | 660 | All eight intervals |
| App model pricing | 314 | 386 | 386 | At 568 × 320, only 288 pixels remained even before showing a rate suggestion |
| Board General | 842 | 985 | 985 | Expanding the MCP catalog reaches 7952 on the compact phone |
| Board defaults | 772 | 988 | 988 | Ticket defaults and suggested engines |
| Board Appearance | 537 | 680 | 877 | Board theme through Board layout |
| Warmed repository context | 277 | 411 | 484 | Both Investigation and Implementation map summaries present |
| Dreaming | 359 | 431 | 431 | At 568 × 320, the menu and tabs left 161 pixels for the schedule and approval preferences |
| Code health | 2079 | 2297 | 2297 | Full checklist, independent of Dreaming |
| Deployments and hooks | 1237 | 1471 | 1471 | Deployment and stage fields |
| App and board notification destinations | 782 | 1202 | 1216 | Also check inherited overrides and Matrix connection mode |
| Board publishing | 571 | 756 | 833 | Separate repository and custom homepage link |
| Matrix session | 500 | 618 | 647 | Trusted devices expanded, up from 491 collapsed on the compact phone |
| Ticket template | 986 | 1563 | 1702 | Include optional fields and added goals |
| Editable ticket | 755 | 1351 | 1365 | Existing To do ticket with details open |
| Product knowledge entry | 438 | 507 | 524 | Reference preview with a long summary, up from 421 on the compact phone |

## Other blocks that need both buttons

- Board YOLO settings needed 272 pixels with only 150 available at 568 × 320.
  Both buttons stay disabled until settings change. Saving preferences grants
  no execution approval. App Agent permissions is read-only.
- Check category instructions, Lesson edits and release drafts in landscape.
  These can fit in portrait and still require scrolling below the menu in landscape.
  Keep Start release at the bottom.
- Each interview answer saves independently. Long suggestion lists and previously
  attached files can extend an answer. Keep Skip question at the bottom.
- In the knowledge audit dialog, show the second Save only for a rewrite.
  Keep deletion and merge actions beside their confirmations.

## Short blocks and conditional cases

- App Codex settings, both warning thresholds and board cache settings each keep
  one Save. Empty-cache actions below the board Save do not extend its reach.
- With no map measurements, repository context fits on the compact phone.
  Inserting two representative coverage summaries in the demo pushed Save
  beyond the available 472 pixels. Keep Reset limit beside the bottom Save.
  Codebase Memory has a separate Enable or Disable action.
- The prompt override field through Save measured 296 pixels on the compact phone.
  Bundled comparisons above the editor and answer examples after the form do not
  count. The editor adds the top Save when resizing or extra choices push the
  bottom Save beyond the available height.
- The Google client fields fit even with setup instructions open above them.
  A new bot connection fit at 280 pixels. An existing bot can list arbitrarily many
  linked destinations between its token and Save. The editor adds the top Save
  when the block exceeds the viewport height.
- Product entry previews grow with the summary and rewrite suggestion. Create entry is a distinct
  action. Keep skill Review changes and Confirm save in their two-step flow.

## Submission boundaries

- `fragments/board-settings.html` renders app, general and board-defaults separately.
  Install MCP configuration belongs to `mcp-form`. Keep it separate from General.
  Preserve the section, revision and token of each editor.
- In `notification-settings.js`, Connect can become the default submitter and
  change both Save buttons to secondary styling. The top Save delegates to the
  bottom one to preserve Enter and the named choice. Matrix session buttons carry CREATE
  or UPDATE. Keep private-field clearing in `integration-forms.js` on a single submission.
- `publishing.js` saves in place while retaining the destination draft. Keep homepage
  actions independent. Preserve the single status region and the one-way integration notice.
- `restart-forms.js` guards pending writes and builds form data with the submitter.
  Preserve that path, native validation and the original default action. Ticket
  category handling can resubmit with the original button. Preserve attachments,
  Ready flags and template deletion confirmation. Keep Register ticket, Register
  and add another, AI Rewrite and Start release in their current locations.
- Keep Save and enable uploads, setup confirmation, approval, removal and publication
  decisions with their evidence. This includes dynamically created investigation
  approvals and proposal reviews. Preserve disabled implicit-submit guards and
  explicit confirmation requirements.

Use isolated fixtures for populated bot lists and answer attachments. Check both
Save buttons and Enter with a held response, then verify recovery after rejection
and persistence after success. Keep live integrations disconnected in the demo.
