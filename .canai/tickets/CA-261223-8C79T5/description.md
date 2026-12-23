Product knowledge currently maintains both Title and Summary. Entries created through Investigations and Dreaming often populate both fields with identical text. Maintaining a separate title adds unnecessary work without providing a distinct function.

Remove Title from Product knowledge throughout the application. Use Summary as the single label for entries.

## Requirements

- Remove Title from the editor, validation, data model and newly persisted entries.
- Use Summary for display, sorting, search, entry selection, reviews, history and usage views. Keep entry text searchable.
- Update all creation and editing workflows, including Investigations, Dreaming, proposal reviews and knowledge migration, to work without a separate title.
- Retain the existing automatic summary fallback when Summary is left blank.
- Maintain compatibility with previously stored entries and review records. Preserve existing summaries, entry text, categories, stable IDs and ticket links.
- Preserve the existing distinction between facts and references in AI prompts.

## Scope exclusions

Leave Lessons, ticket titles, investigation titles and the rules governing knowledge suggestions and approval unchanged.