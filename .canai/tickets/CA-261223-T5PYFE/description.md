Give Canai a way to collect generated files directly from a harness run while keeping the source checkout read-only during investigations.

- Support a confined producer that can generate a file from concise instructions and permitted inputs. Passing the file as text or Base64 in a tool call would still spend tokens.
- Give each attempt its own temporary output area and return only file IDs and metadata to the model. Canai must be able to stream the bytes without the browser having access to the worker filesystem.
- Reject arbitrary host paths, redirected files, and references from other attempts. Keep existing restrictions on source writes, network access and private chats.
- Enforce file count, byte and temporary storage limits during generation and collection. Clean up abandoned outputs on failure, cancellation and restart.
- Advertise this capability only where supported. Keep ordinary conversations usable when an export is unavailable.

**Open questions**
- What byte limits should apply per file and per run, and how much temporary storage should Canai reserve?