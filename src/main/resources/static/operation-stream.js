const interrupted = "The response was interrupted. Try again.";

// Only an explicit terminal error confirms the operation failed.
export class OperationFailure extends Error {
  constructor(message, field) {
    super(message);
    this.field = field;
  }
}

export async function readOperation(response, onProgress, maxProgress = 99) {
  if (!response.ok) {
    const denied = response.headers.get("X-Canai-Forbidden");
    if (denied) throw new Error(denied);
    const message = response.headers.get("Content-Type")?.startsWith("text/plain")
      ? await response.text() : "";
    throw new Error(message || "Request failed. Reopen the editor and try again.");
  }
  if (!response.body || !response.headers.get("Content-Type")?.startsWith("application/x-ndjson")) {
    throw new Error(interrupted);
  }
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let pending = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) throw new Error(interrupted);
      const lines = (pending + value).split("\n");
      pending = lines.pop();
      for (const line of lines) {
        const event = JSON.parse(line);
        if (event?.type === "result" && event.result) return event.result;
        if (event?.type === "error") throw new OperationFailure(event.message || interrupted, event.field);
        if (event?.type !== "progress") throw new Error(interrupted);
        const { progress, message } = event;
        if (typeof message === "string" && message.trim()
            && (progress === null || Number.isInteger(progress)
              && progress >= 0 && progress <= maxProgress)) {
          onProgress(progress, message);
        }
      }
    }
  } catch (failure) {
    if (failure instanceof SyntaxError) throw new Error(interrupted);
    throw failure;
  } finally {
    reader.cancel().catch(() => {});
  }
}
