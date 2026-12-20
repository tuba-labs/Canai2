## Background

Canai currently creates the gh-pages branch when the first development blog article is published. Every publication regenerates the website’s root index. This prevents users from configuring a site immediately and makes it difficult to maintain a custom project presentation alongside the generated blog.

## Desired behaviour

Separate ownership of the project website from ongoing development blog publication.

Add a one-time **Create default homepage** action under Board settings → Publishing & notifications → Development blog. Follow the existing settings design and explain what the action creates, which permissions it requires and how the owner can customize the result.

When publishing is enabled, initialize the generated blog branch with an empty development log so that setup can proceed before any ticket reaches manual testing. Use a dedicated canai-blog branch for integrated publishing.

The optional homepage action should provide a simple, responsive project presentation with editable introductory content, project navigation and a link to the development blog. Include a build script and GitHub Actions workflow that assemble the website and deploy it to GitHub Pages.

## Publishing workflow

- Keep the editable homepage, styling and build configuration under project ownership.
- Publish generated articles, screenshots, optional details, styling and the blog index to the dedicated blog branch.
- Trigger the website workflow after confirmed blog publication using repository_dispatch. Support rebuilding when the owner changes the website itself.
- Assemble the generated blog under /devblog/ and generate navigation links to the available public pages. Keep the root homepage customizable across subsequent builds.
- Allow owners with existing websites to consume the same generated blog through their own build process without installing the default homepage.
- Support the resulting public blog location in article links, announcements, screenshots and video descriptions.

## Compatibility and safeguards

Reuse the existing BlogRenderer, publication journal and delivery recovery mechanisms where practical. Preserve existing publication history, explicit board-level consent, article visibility rules and the exclusion of automatic historical backfill.

Keep existing standalone gh-pages installations working. Never silently migrate an existing site, overwrite owner-maintained files, replace an unrelated branch or force-push. Repeated initialization and interrupted setup must be safe to retry.

The current GitHub App publication token requests Contents access only. Isolate any additional Workflows permission required to install the generated workflow from ordinary blog publication. Explain missing permissions, branch protection conflicts, required GitHub Pages configuration and delivery failures through actionable feedback. Distinguish successful content publication from successful website deployment.

Document both the default setup and integration into an existing website. Include automated coverage using Git and GitHub test doubles, and verify the settings interactions and generated website in a browser.

## Design questions for review

Confirm where the editable website sources should be installed and whether protected branches should use a pull request or a downloadable setup package. Determine how existing standalone installations can explicitly opt into integrated publishing and how the public blog URL should be configured for custom websites.

Automatic creation of a project homepage merely by enabling blog publishing is excluded. Homepage creation remains an explicit, optional action.