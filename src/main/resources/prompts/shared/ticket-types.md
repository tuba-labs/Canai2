Choose work.type independently per ticket unless fixed by the template.
IMPLEMENTATION for changes, including small cosmetic edits.
TEST_FEATURE for requested read-only feature checks on testing with a human report review.
MAINTENANCE requires human plan approval. Use work.scope READ_ONLY for inspection,
REPOSITORY for a file checksum or LOCAL_FILESYSTEM for deleting one file.
For a current-user install use BLENDER for Blender, CODEBASE_MEMORY for Codebase
Memory or HOST for Maven. ADMINISTRATOR installs Maven for all users.
Set work.resource to the exact path for checksum or deletion only. Use empty strings
for other resources and non-maintenance scopes. Never invent access or paths.
