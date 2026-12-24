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
    const body = await response.text();
    const denied = response.headers.get("X-Canai-Forbidden");
    if (denied) throw new Error(denied);
    const message = response.headers.get("Content-Type")?.startsWith("text/plain")
      ? body : "";
    throw new Error(message || "Request failed. Reopen the editor and try again.");
  }
  if (!response.body || !response.headers.get("Content-Type")?.startsWith("application/x-ndjson")) {
    await response.text();
    throw new Error(interrupted);
  }
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let pending = "";
  let terminal;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) {
        if (!terminal || pending.trim()) throw new Error(interrupted);
        if (terminal.type === "error") {
          throw new OperationFailure(terminal.message || interrupted, terminal.field);
        }
        return terminal.result;
      }
      const lines = (pending + value).split("\n");
      pending = lines.pop();
      for (const line of lines) {
        const event = JSON.parse(line);
        if (terminal) throw new Error(interrupted);
        if (event?.type === "error" || (event?.type === "result" && event.result)) {
          terminal = event;
          continue;
        }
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
