## Purpose

Allow a board to publish its development blog to a dedicated GitHub repository independently of the application's source repository. This enables projects to maintain a separate public website while retaining their existing source repository and development workflow.

## Publishing destination

Add a destination toggle under **Board settings → Publishing & notifications → Development blog** with two choices.

- **Source repository** — the default, preserving existing behaviour for new and existing boards.
- **Separate repository** — enter an existing GitHub repository URL. Validate the repository and required publishing access through the existing GitHub integration.

Persist the selection per board. A publishing repository can serve only one board. Follow the existing settings layout and show destination-specific fields and guidance alongside the relevant controls.

## Publishing behaviour

Use the selected destination consistently for blog initialization, generated articles, screenshots, indexes, Dreaming posts, Git pushes, recovery, website build requests and optional homepage setup. Review, replacement and downloadable homepage setup files must reflect the selected destination.

Derive the default public blog URL from the publishing repository while preserving support for the existing custom public URL setting. New announcements and video descriptions must use the effective public blog URL.

Keep source checkout operations, testing, ticket storage and board history synchronization bound to the original application repository. Publishing credentials and permissions must be resolved for the selected destination independently.

## Changing destinations

Allow switching after publication has started. Maintain independent publication histories and leave every abandoned site permanently untouched. Stop pending publication retries, recovery operations and build requests against the abandoned destination.

Do not migrate or backfill historical content. A ticket previously published to another destination is permanently excluded from the new site, including subsequent corrections, retests, status changes and video updates. Its articles and references must also be absent from the new site's generated indexes. Newly eligible, previously unpublished tickets follow the normal publication workflow.

Preserve these rules across restarts and interrupted publication attempts. Keep destination changes separate from the existing standalone-to-integrated publishing migration.

## Generated homepage links

Provide exactly four choices for the generated homepage's repository links.

- **Testing branch** — link to the application's configured testing branch.
- **Source repository** — link to the application's main GitHub repository page.
- **None** — omit repository links.
- **Other** — accept a custom URL.

Apply the selection consistently to generated homepage content, including setup downloads. Keep navigation to the development blog independent of this choice. Avoid unintended links to the publishing repository or application source when links are disabled or customized.

## Scope and compatibility

Repository creation, migration of historical blog content and sharing a publishing repository between multiple boards are excluded. Preserve existing publishing enablement, disclosure settings, homepage overwrite safeguards and supported website integration behaviour. Update the development blog documentation to explain setup, access requirements, link choices and the permanent consequences of switching destinations.