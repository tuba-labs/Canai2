Show images and playable videos produced by the harness or its tools in investigation replies while avoiding the token overhead of transferring media through model-generated text. Generating or examining an image still incurs usage.

- Collect only images and videos produced during the current attempt. For native Codex images, use the saved file location reported by the completed image-generation event. Collect video files separately from the harness or its tools.
- Validate each file's origin, content type and size, enforce existing export limits and register verified files for the current attempt.
- Provide the AI with lightweight references using the existing `name` and `fileId` attachment contract. Keep binary content, Base64 and filesystem paths out of replies.
- Use the harness to import only the files selected by reference in the reply. Preserve read-only investigation permissions.
- Save accepted media as investigation attachments that remain available after reopening or archiving the conversation.
- Use the existing inline image preview and provide inline video playback with controls. Include download links for both.
- Release temporary outputs on completion, failure or cancellation. Deliver the textual answer even if media collection or validation fails.
- Preserve existing attachment generation and download functionality.
- Exclude new media generation services, browser recording and changes to blog or YouTube publishing.

Live native Codex image generation has not yet been verified under Canai's read-only investigation permissions.