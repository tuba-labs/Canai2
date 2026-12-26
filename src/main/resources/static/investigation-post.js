import { blocked, mutate, MutationBlocked } from "./restart.js";

function notSent(action, failure) {
  const reason = failure.reason === "restart" ? failure.message
    : failure.reason === "timeout" ? "The session check timed out."
    : "Could not check the Canai session.";
  const message = action === "messages" || action === "steer";
  return (message ? "Message not sent. " : "Request not sent. ") + reason;
}

async function rejection(response) {
  if (response.headers.get("content-type")?.startsWith("text/plain")) {
    const detail = await response.text().catch(() => "");
    if (detail.trim()) return detail;
  }
  if (response.headers.has("X-Canai-Restart")) return "Canai is restarting. Try again after restart.";
  if (response.status === 403) return "Session changed. Check your draft and submit again.";
  return "Canai rejected the request (HTTP " + response.status + "). Check your entries.";
}

function submissionMessage(action, body) {
  if (action.startsWith("creation/")) {
    return { APPROVE: "Starting ticket creation…", RESUME: "Resuming ticket creation…",
      REJECT: "Rejecting plan…", REQUEST_CHANGES: "Requesting plan changes…",
      PAUSE: "Requesting a pause…", STOP: "Requesting a stop…" }[body.get("command")];
  }
  if (action === "messages" && body.has("interview")) return "Submitting ticket request…";
  return {
    "reject-suggestion": "Rejecting ticket suggestion…", "undo-rejection": "Restoring ticket suggestion…",
    permission: "Sending tool decision…",
    promote: "Registering tickets…",
    messages: "Sending message…", steer: "Sending message…",
    draft: "Requesting drafts…", retry: "Requesting retry…", stop: "Stopping investigation…",
    compact: "Requesting compaction…", review: "Submitting review…",
    "knowledge/decision": "Saving knowledge decision...",
    category: "Saving category decision…", knowledge: "Saving knowledge decision…",
    trash: "Deleting investigation…", update: "Updating investigation…"
  }[action];
}

export function investigationPost(page, revision, error, reconcile) {
  const temporary = new Map();
  window.addEventListener("canai-status", () => {
    for (const [report, ai] of temporary) {
      if (blocked(ai)) continue;
      temporary.delete(report);
      report("");
    }
  });

  return async function post(action, data = {}, report = error, { progress, trigger } = {}) {
    const headers = { "X-Canai-Token": page.dataset.token };
    const submitted = revision();
    const ai = ["messages", "steer", "draft", "retry", "compact", "review"].includes(action);
    let body;
    if (action === "promote") {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify({ ...data, revision: submitted });
    } else {
      body = data instanceof FormData ? data : new URLSearchParams(data);
      body.set("revision", submitted);
    }
    temporary.delete(report);
    report("");
    const start = Date.now();
    let response;
    try {
      response = await mutate(location.pathname + "/" + action, {
        method: "POST", body, headers, trigger, progress: progress ?? submissionMessage(action, body)
      }, ai);
    } catch (failure) {
      if (failure instanceof MutationBlocked) {
        console.warn("Investigation session check", failure.reason, failure.status ?? "");
        temporary.set(report, ai);
        report(notSent(action, failure));
        return false;
      }
    }
    // AI requests return Accepted, synchronous edits return No Content. An HTML
    // login page or proxy returning 200 must never cause the draft to be erased.
    if (response?.status === (ai ? 202 : 204)) return true;
    const restart = response?.headers.has("X-Canai-Restart");
    if (restart || (response?.status >= 400 && response.status < 500)) {
      console.warn("Investigation submission rejected", response.status, Date.now() - start, "ms");
      if (response.status === 409 && !restart) {
        const reason = await rejection(response);
        if (action === "category" || action === "knowledge/decision") report(reason);
        reconcile(action, { revision: submitted, reason });
        return false;
      }
      const message = await rejection(response);
      if (restart) temporary.set(report, ai);
      const notDelivered = restart && (action === "messages" || action === "steer");
      report(notDelivered ? "Message not sent. " + message : message,
        response.headers.get("X-Canai-Field"));
    } else {
      // A gateway error can also follow a successfully accepted write.
      console.warn("Investigation submission unconfirmed", response?.status ?? "no response",
        Date.now() - start, "ms");
      reconcile(action);
    }
    return false;
  };
}
