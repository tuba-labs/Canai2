import { mutate, MutationBlocked } from "./restart.js";

function notSent(action, failure) {
  const reason = failure.reason === "restart" ? failure.message
    : failure.reason === "timeout" ? "The session check timed out."
    : "Could not check the Canai session.";
  return (action === "messages" ? "Message not sent. " : "Request not sent. ") + reason;
}

async function rejection(response) {
  if (response.headers.get("content-type")?.startsWith("text/plain")) {
    const detail = await response.text().catch(() => "");
    if (detail.trim()) return detail;
  }
  if (response.headers.has("X-Canai-Restart")) return "Canai is restarting. Try again after restart.";
  if (response.status === 403) return "Session changed. Check your draft and submit again.";
  if (response.status === 409) return "This investigation changed. Check the latest message.";
  return "Canai rejected the request (HTTP " + response.status + "). Check your entries.";
}

export function investigationPost(page, revision, error, unconfirmed) {
  const temporary = new Map();
  window.addEventListener("canai-status", ({ detail }) => {
    for (const [report, ai] of temporary) {
      if (detail.phase === "RESTARTING" || (ai && detail.phase === "AI")) continue;
      temporary.delete(report);
      report("");
    }
  });

  return async function post(action, data = {}, report = error) {
    const headers = { "X-Canai-Token": page.dataset.token };
    const ai = ["messages", "retry", "compact"].includes(action);
    let body;
    if (action === "promote") {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify({ revision: revision(), ...data });
    } else {
      body = data instanceof FormData ? data : new URLSearchParams(data);
      body.set("revision", revision());
    }
    temporary.delete(report);
    report("");
    let response;
    try {
      response = await mutate(location.pathname + "/" + action, { method: "POST", body, headers }, ai);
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
      console.warn("Investigation submission rejected", response.status);
      const message = await rejection(response);
      if (restart) temporary.set(report, ai);
      report(message);
    } else {
      // A gateway error can also follow a successfully accepted write.
      console.warn("Investigation submission unconfirmed", response?.status ?? "no response");
      unconfirmed(action);
    }
    return false;
  };
}
