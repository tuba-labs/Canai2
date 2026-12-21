Add a Skills section under Knowledge on each board. Provide one editor for creating new skills and maintaining existing repository skills.

Skills describe reusable procedures, including when to use them, how to perform the work and how to verify the result. Keep Product knowledge responsible for approved product behaviour, Lessons responsible for advisory engineering experience and Category instructions responsible for category-specific guidance. Explain these distinctions in the editor to discourage duplication.

Discover existing repository skills and allow users to edit their name, description and Markdown instructions. Support the existing SKILL.md format and preserve additional metadata, references and supporting files. Existing skills must remain readable when their directory name differs from their declared name.

Keep skills version-controlled alongside the source code. Follow the existing Git integration and concurrency safeguards. Make the target branch and proposed changes clear before explicit human confirmation. Determine during design how skill changes enter the testing branch using the existing repository workflow.

Keep the editor scoped to repository skills. Exclude personal and system skills, automatic skill generation, automatic changes to agent instructions and a separate execution or scheduling mechanism. Follow the ui-design skill and existing Knowledge interface conventions.