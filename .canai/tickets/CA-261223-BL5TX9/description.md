Apply `.agents/skills/ui-design/SKILL.md` across Canai so the same task looks and behaves consistently in every view. Recheck each view against the current skill and the requirements below. Earlier UI decisions and tests do not exempt a view from the skill. Update outdated assertions without losing behavioural coverage.

Complete the 18 subtasks in order as one Sequential subtasks ticket. Reuse shared fragments and `app.css` theme variables. Preserve workflows, permissions, defaults and submission contracts.

## Shared rules

1. **Actions and layout.** Follow the closest comparable view and use the shared `.primary-action` and `.secondary-action` styles. Give each decision one clear primary action. Use specific verbs, extra space around destructive actions and secondary styling for cancellation, including category removal. Keep visual and keyboard order aligned. Changing button order must never make Enter accidentally reject, delete, publish or approve.
   - Add shared gaps and wrapping to action rows. Keep settings compact, with named sections, aligned label and control columns, descriptions below controls and subtle dividers. Give Scheduling a visible heading in application defaults. Remove redundant card decoration without redesigning settings. Stack columns as needed.
   - Preserve centred constrained pages, full-width navigation and `boardBackLink` before the heading.

2. **Validation and recovery.** Handle native and server validation in the active form. In `restart-forms.js`, map response errors to their actual fields rather than combining them into one alert. Exclude unrelated alerts and keep form-level failures distinct.
   - Retain safe edits, including across recoverable redirects. Reveal the affected tab, details, dialog or conditional section. Give each actionable error an ID, display it beside its field and include it in `aria-describedby` alongside existing help. Set `aria-invalid` and focus the first invalid control after unlocking. Clear stale errors and invalid states after correction.
   - Do not echo secrets, include credentials or sensitive uploads in restored server-side form data, or repopulate file inputs. Client-side validation need not clear a file the user has already selected. Explain what the user must supply again.

3. **Single choices.** For single-choice fields with 2–6 meaningful options, show all choices in a labelled `.segments` group of same-name native radios, each inside a label. Share Thymeleaf and JavaScript rendering where practical. Follow `dashboard-filters.js` and `fragments/ticket-statistics.html`.
   - Count the full set before temporary filtering or disabling. Count All, Other, inherited defaults, No template and other real choices with empty values. Exclude prompts and preserve an initially unanswered state. Use a suitable larger-list control for 7+ choices. Keep Investigation Field including All text (7), Effort including Tool default (7), Card colour including Automatic (8) and Board theme (10) as larger selectors. Keep independent flags and multiple selections as checkboxes.
   - Preserve labels, help, defaults, reset, disabled and locked states, focus and selection on refresh, and the single submitted name/value. Keep filter and save timing. Update select-specific JavaScript and CSS assumptions, including generated controls and the handlers in `ticket-maintenance.js`, `ticket-templates.js`, `board-deployment.js` and `investigation-picker.js`.
   - Preserve explicit commands such as immediate board priority changes and test verdicts. Arrow keys must never commit a write. Let long segment labels wrap or stack. Override the 5rem height cap where needed so small groups and focus rings remain visible without internal scrolling.

4. **Dialogs and confirmations.** Reference visible dialog headings through unique `aria-labelledby` IDs. Focus the first field or, when instructions or a proposal need reading, the heading. Allow safe Escape and return focus to the opener or a logical replacement after refresh.
   - Destructive confirmations must name the target, explain the consequences and initially focus the safe action. Reuse the Delete ticket and Replace homepage patterns. Cover bulk deletion as well as the actions below. Preserve counts, item lists, warnings, prerequisites, explicit authorisation and undo where available.

## Investigation suggestions and reviews

5. **Ticket suggestion cards.** On each editable Investigation suggestion, use one row whenever it fits, in this visual and keyboard order:
   - Left: Mark ready, Skip design and AI tests checkboxes.
   - Right: Reject suggestion, Edit ticket and Register ticket. Leave extra space after Reject suggestion. Use restrained danger styling for rejection, secondary styling for editing and Register ticket as the sole primary action.
   - Wrap into two rows when necessary, options first. Preserve each ticket type’s actual defaults and visibility, prerequisite preview, editor links, multiple selection, single and bulk registration, undo and historical cards. Use a safe, named confirmation for suggestion rejection. Cover `board/investigation.html`, `investigation-review.js`, `app.css` and the card-order assertion in `InvestigationControllerTest`.

6. **Review decisions.** Align ticket creation, backlog planning, YOLO and maintenance reviews. Put Reject first, separated from Request changes, with the specific approval action last. Retain Send changes where applicable. Cover `investigation-creation.js` and `investigation-yolo.js`.
   - Use Reject then Approve merge in category reviews. Explain permanent removal and preserve conflict resolution. Keep comparable knowledge and Dreaming decisions consistent. Distinguish private acceptance from publication and preserve explicit consent, warnings and checks for restricted actions.

## Changes by area

7. **Board and setup.** Replace the cycling Ready for RC button with All, RC and Non-RC segments. Retain the active filter through polling. Apply the count rule to quick registration type, testing branch including Create a new branch, and source branch. Retain source commit feedback.
   - Preserve the field identifier for board name and Git URL errors through the connection stream and focus the offending field rather than Connect. Retain safe branch names, selections and discovery setup inputs on validation failure.

8. **Engines and pricing.** Apply the count rule to harness and model choices across app and board defaults, pricing, tickets, templates and Investigation. Preserve saved options, inherited values, rewrite previews and pricing metadata.

9. **Tickets and templates.** Cover ticket type on create, edit and recovery drafts, registration priority (4) and the six maintenance access levels. Apply the count rule to starter templates. Convert template type, priority, permitted access and the On/Off choices for included Mark ready, Skip design and AI tests. Keep inclusion checkboxes distinct.
   - Preserve type-specific fields, sequential subtasks, engine choices, icons, Micro and YOLO warnings and read-only restrictions. Apply field recovery to tickets and templates, including type, access, file, subtasks, colour, categories, attachments, prerequisites, branch and flags.
   - Separate Cancel all from skip and stop actions. Separate Delete template from Save template and replace the generic browser confirmation with a named dialog identifying the template and explaining the effect.

10. **Interviews and feedback.** In `answer-field.js`, cover Boolean and Choice questions in Needs input and Investigation, counting Other when available. Keep required Other comments, skip, revisiting and free-form answers intact. On recoverable ticket feedback failures, retain submitted interview answers, comments and goal responses where still current.

11. **Investigation.** Convert context Source (6), Status (5), Archive (3), ticket Output (One ticket or Suggest a breakdown) and the category merge survivor (2). Apply the count rule to context category, ticket template and knowledge overwrite targets. Preserve disabled sources, context result checkboxes and multiple expertise selections. Link date and regex errors to their fields. Keep ticket creation options recoverable after failure.
   - Name Create tickets, Ticket suggestion and generated knowledge/category review dialogs through their visible headings. Focus proposal headings when users need to read before deciding. Return context picker focus to Add context when opened by that button or the composer when opened by slash command.
   - Include the Investigation title and existing consequences in the deletion dialog. Initially focus Keep investigation.

12. **App and board settings.** Convert Running placement (4), correcting First column and Last column, deployment schedule (3), publishing destination (2) and homepage link preference (4). Apply the count rule to prompt placeholder references. Preserve dependent controls and existing overrides.
   - Apply field recovery wherever users can correct input, including defaults, fact length, caching, deployment, recovery, timeouts, code health, stage hooks, pricing, prompts, permissions and skills. Keep numeric field errors associated alongside help text.

13. **Integrations.** Convert notification provider (4), bot provider (2), YouTube visibility (3), Made for kids (2) and altered or synthetic content (2). Apply the count rule to Matrix senders and saved bot connections. Preserve provider switching, credential clearing, dependent controls and existing overrides. Apply field recovery to notification destinations, bot connections, Matrix sessions and YouTube settings.
   - Separate notification removal and default restoration from saving. Separate Disconnect and clear data from Disable uploads. Emphasise Save Google client in its own form.

14. **Knowledge and Dreaming.** Convert Apply text (Append, Replace, Merge manually), Keep category (2) and regression dismissal reason (2). Apply the count rule to Product knowledge and Lessons category filters, manual merge destinations, Dreaming run and review categories and move/merge destinations. Use Create category and Save category. Keep the swatch and value blank while No color is checked and restore the selected colour when unchecked.
   - Apply field recovery to knowledge editing and reviews. Use safe, named confirmations for manual category merges and Dreaming bulk rejection. Retain the explanation of deleted categories and aliases.
   - In `dreams.js`, advance only after the server accepts the current review. Retain the active finding and draft on failure. In `investigation-category.js`, recalculate Apply availability and restore valid controls and focus after a confirmed submission rejection. Keep an accessible completion heading and Close action after a merge. For uncertain results, direct the user to check the latest state before retrying.

15. **Releases.** Convert Test scope to All, AI only and Manual only. Replace custom release review and testing buttons and hardcoded colours with shared actions and theme-aware success and danger styling. Separate Reject RC from Approve RC and keep explicit confirmation. Make Save changes primary when editing a release draft and Start release primary when creating one.

16. **Dashboard, Metrics and statistics.** Convert Dashboard Group by (5) and apply the count rule to execution hours. Focus the heading or hour selector when opening execution inspection. On Dashboard and Metrics, link invalid UTC range errors to the date controls and focus the relevant endpoint. Check Dashboard recommendations and ticket history costs with long data. Give genuinely wide tables and code blocks width-constrained `overflow-x: auto` wrappers.

## Progress and verification

17. **Submission safety and accessible progress.** Follow navigation safety in `restart.js`, `restart-forms.js` and the Investigation scripts. Show exactly one modal indicator for unconfirmed writes, including ordinary Investigation Send, live steering and plan approvals, from session checks through completion of the response body. Switch to inline progress only after a confirmed, recoverable background handoff.
   - Keep streams and downloads protected until complete. Preserve drafts on failure, prevent duplicate submissions and unsafe dismissal, honour supported cancellation and restore focus and controls. Never automatically retry a write or replay an uncertain submission.
   - Use delayed global progress for disposable filtering, history, refresh and reproducible statistics views. Keep polling quiet and retain modal protection for actual report downloads.
   - Use named green native progress at full width and 0.8rem height, including Ask AI and release progress. Preserve known totals and estimates, omit unknown values and respect reduced motion. Give progress dialogs accessible names. Wrap descriptive text in `role="status"` outside inert forms. Announce meaningful activity changes on running ticket and Investigation cards without narrating every timer tick.

18. **Cross-view verification.** The audit was source-only. Check responsive behaviour in a browser and fix observed clipping. Check long labels, board and category names, context and category filters, app defaults, harnesses, pricing, templates, release drafts, ticket rewrite reviews, Dashboard recommendations and ticket history costs.
   - For each subtask, check affected states in light and dark themes at wide and narrow widths with long content. Exercise Tab, arrows, Space, Enter, Escape, reset, refresh, submitted values, disabled options, empty/loading states and error recovery.
   - Update relevant controller, JavaScript and browser checks, including proposal order, deployment controls, notifications, form errors and progress. Follow `AGENTS.md` for focused checks and combined verification, including the Maven wrapper’s `verify` goal for shared infrastructure. Report results and any gaps.

## Ordered subtasks
Align shared action styles, settings rows and responsive spacing
Unify browser and server validation with field errors and focus recovery
Share accessible segmented controls for static and changing choices
Standardise dialog titles, keyboard focus and destructive confirmations
Arrange Investigation ticket suggestion options and actions in one responsive row
Align plan decisions in ticket creation, backlog planning, YOLO and maintenance reviews
Update board filters, quick registration, board connection and setup
Unify engine and pricing choices across settings, editors and chat
Update ticket registration, recovery, maintenance and templates
Unify interview answers and retain unsaved ticket feedback
Update Investigation context, ticket creation and review controls
Align app settings, board settings, hooks, publishing and prompt controls
Update notification, bot, Matrix and YouTube forms
Align knowledge and Dreaming reviews and recover failed category edits
Standardise release candidate actions and testing controls
Align Dashboard, Metrics and statistics controls and table layouts
Guard submissions through confirmation and unify accessible progress
Complete cross-view regression coverage and resolve remaining layout issues