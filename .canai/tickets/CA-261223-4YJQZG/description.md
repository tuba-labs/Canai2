Make every existing AI attachment flow use file references so users can download files through Canai without embedding file bodies in model replies.

- Update the chat instructions, reply contracts and processing for regular, private, category and resumed conversations. Keep old inline text and Base64 replies readable. Explain when the selected harness cannot generate a download.
- Resolve only outputs owned by the successful attempt. Stream each selected file into its owning record and keep existing download links, previews, ordering, follow-up references and archive behaviour.
- Preserve direct uploads for chat, live input, tickets, comments, interview answers and test responses. Preserve ownership, ID remapping and atomic saves when selected files become ticket attachments.
- Keep report screenshots and videos outside model messages. Retain their format, privacy and publication checks. Do not give extra workflows permission to publish files.
- Respect destination size limits before copying into Git-backed ticket history. Reject oversized transfers clearly without losing the original.