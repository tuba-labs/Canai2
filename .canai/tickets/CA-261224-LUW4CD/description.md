Allow agents to include optional images with the required written verification for each sequential subtask attempt. Keep each attempt’s evidence together so reviewers can compare a failed attempt with its successful retry.

- Reuse the verified image references and media handling from direct prerequisite CA-261224-NZNZ8G. Responses must use lightweight image references, not binary data, Base64 or filesystem paths.
- Support images in both [intermediate `refresh_testing` checkpoints and the final subtask response](repo:src/main/java/org/tubalabs/canai/app/ticket/execution/SubtaskCheckpoints.java#L48-L114) of each batch.
- Validate image ownership, format and size using existing safeguards. Reject invalid references and references belonging to another attempt or ticket.
- Associate images with the exact attempt that supplied them, including completed, unchanged, failed and corrected attempts. An unchanged attempt can provide images without creating a commit.
- Preserve earlier images across retries, corrections, interrupted runs and ticket archival. Resuming a batch must not duplicate recorded images.
- Make images available as soon as the attempt is recorded, including while the ticket is running, paused or awaiting input. Do not apply the [Test or Done restriction for report screenshots](repo:src/main/java/org/tubalabs/canai/http/ticket/TicketWorkReports.java#L30-L35).
- In the existing [expandable subtask verification](repo:src/main/resources/templates/fragments/subtasks.html#L82-L89), show accessible, lazily loaded thumbnails beneath the corresponding attempt’s written verification. Allow opening each image at full resolution.
- Preserve compatibility with existing text-only responses and historical attempts.
- Keep these images out of automatic development blog publication. Video support is outside scope.