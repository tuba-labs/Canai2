import { spawn } from "node:child_process";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { once } from "node:events";
import assert from "node:assert/strict";
import { checkDeploymentControls } from "./deployment-controls.mjs";

const [, , directory, port, browser] = process.argv;
const base = "http://127.0.0.1:" + port;
const path = name => join(directory, name);
const profile = path("profile");
const child = spawn(browser, ["--headless=new", "--disable-background-networking",
  "--disable-extensions", "--no-first-run", "--no-default-browser-check",
  "--remote-debugging-port=0", "--user-data-dir=" + profile, base + "/settings"],
  { windowsHide: true, stdio: "ignore" });

let socket;
let sequence = 0;
function command(method, params) {
  const id = ++sequence;
  return new Promise((resolve, reject) => {
    function reply(message) {
      const data = JSON.parse(message.data);
      if (data.id !== id) return;
      socket.removeEventListener("message", reply);
      if (data.error || data.result.exceptionDetails) reject(new Error(JSON.stringify(data)));
      else resolve(data.result.data ?? data.result.result?.value);
    }
    socket.addEventListener("message", reply);
    socket.send(JSON.stringify({ id, method, params }));
  });
}

function evaluate(expression) {
  return command("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true });
}

// Exercise normal servlet admission independently of the always-readable status endpoint.
async function readAssets(done) {
  let count = 0;
  while (!done()) {
    const response = await fetch(base + "/restart.js", { signal: AbortSignal.timeout(5000) });
    assert.equal(response.status, 200);
    assert.ok((await response.text()).includes("canai-connected"));
    count++;
    await delay(50);
  }
  return count;
}

async function sampleWrites(done) {
  let rejected = 0, pause = 0, firstFailure;
  do {
    const write = await fetch(base + "/markdown/preview", { method: "POST", body: "probe",
      headers: { "Content-Type": "text/plain" }, signal: AbortSignal.timeout(5000) });
    const message = await write.text();
    if (write.status === 503) {
      assert.equal(write.headers.get("X-Canai-Restart"), "RESTARTING");
      firstFailure ??= Date.now();
      rejected++;
    } else {
      assert.equal(write.status, 200);
      assert.ok(message.includes("probe"));
      if (firstFailure) {
        pause = Math.max(pause, Date.now() - firstFailure);
        firstFailure = undefined;
      }
    }
    await delay(15);
  } while (!done());
  assert.equal(firstFailure, undefined);
  return { rejected, sampledWritePauseMs: pause };
}

async function observe() {
  const debug = join(profile, "DevToolsActivePort");
  while (!existsSync(debug)) await delay(50);
  const endpoint = "http://127.0.0.1:" + readFileSync(debug, "utf8").split(/\s/)[0];
  let tab;
  while (!tab) {
    const pages = await (await fetch(endpoint + "/json/list")).json();
    tab = pages.find(page => page.url === base + "/settings");
    if (!tab) await delay(100);
  }
  socket = new WebSocket(tab.webSocketDebuggerUrl);
  await once(socket, "open");
  const deadline = Date.now() + 25000;
  while (!await evaluate('document.readyState === "complete" && !!document.querySelector("#restart-notice")')
      .catch(() => false)) {
    if (Date.now() > deadline) throw new Error(await evaluate("document.title + location.href"));
    await delay(100);
  }
  await evaluate(`document.documentElement.dataset.theme === "dark" ||
    document.querySelector("#theme-toggle").click()`);
  assert.equal(await evaluate("document.documentElement.dataset.theme"), "dark");
  if (directory.endsWith("round-controls")) {
    await checkDeploymentControls({ command, evaluate, directory });
    writeFileSync(path("probes-ready"), "checked");
    return;
  }
  const original = await evaluate(`(async () => {
    const { mutate } = await import("/restart.js");
    const create = await mutate("/r/fixture/investigations", {
      method: "POST", body: new URLSearchParams({ticketToken: ""}),
      headers: {"X-Canai-Form": "1"}
    });
    if (!create.headers.get("X-Canai-Location")) {
      throw new Error("Cannot create investigation draft: " + create.status);
    }
    // A draft has no event stream until its first message. Watch a saved conversation.
    const chat = ${JSON.stringify(process.env.CANAI_FIXTURE_INVESTIGATION)};
    window.snapshots = 0;
    const { watchInvestigation } = await import("/investigation-events.js");
    window.probe = watchInvestigation("fixture", chat, type => {
      if (type === "conversation") window.snapshots++;
    });
    const send = window.fetch;
    window.attempts = 0;
    window.fetch = async (url, options) => {
      if (url === "/uncertain") {
        window.attempts++;
        throw new TypeError("Connection lost after submission");
      }
      return send(url, options);
    };
    await mutate("/uncertain", {method: "POST"}).catch(() => {});
    const input = document.querySelector("#codex-executable");
    const token = document.querySelector("[name=settingsToken]");
    const state = document.querySelector("#restart-notice").dataset;
    const old = token.value;
    input.value = "unsaved editor value";
    window.addEventListener("canai-status", event => {
      const notice = document.getElementById("restart-notice");
      if (event.detail.handover && notice.offsetHeight > 0 &&
          notice.innerText.includes("Eligible Codex runs continue through handover") &&
          notice.innerText.includes("Queued work resumes on the replacement")) {
        window.sawHandover = true;
      }
    });
    window.addEventListener("canai-connected", () => {
      window.recovered = { at: Date.now(), id: state.instance, renewed: old !== token.value,
        preserved: input.value === "unsaved editor value" };
    });
    return state.instance;
  })()`);
  while (!await evaluate("window.snapshots")) {
    if (Date.now() > deadline) throw new Error("No live investigation snapshot");
    await delay(50);
  }
  let done = false;
  try {
    const [routing, assets, writes] = await Promise.all([
      sampleRoute(original).finally(() => { done = true; }),
      readAssets(() => done), sampleWrites(() => done)
    ]);
    assert.ok(assets > 0);
    console.log(JSON.stringify({ ...routing, assets, ...writes }));
  } finally {
    done = true;
  }
}

async function sampleRoute(original) {
  writeFileSync(path("probes-ready"), original);
  let reads = 0, previous = Date.now(), gap = 0;
  let current, switched;
  while (!existsSync(path("stop-probes"))) {
    const response = await fetch(base + "/restart/status", { signal: AbortSignal.timeout(5000) });
    assert.equal(response.status, 200);
    const { status } = await response.json();
    reads++;
    const now = Date.now();
    if (status.instance !== original && !current) {
      current = status.instance;
      gap = now - previous;
    }
    previous = now;
    if (current) {
      assert.equal(status.instance, current);
      if (status.phase === "NORMAL") switched ??= now;
    }
    if (switched) {
      const event = await evaluate("window.recovered");
      if (event?.id === current && await evaluate("window.snapshots >= 2")) {
        assert.ok(event.renewed && event.preserved);
        if (directory.endsWith("round-1")) assert.ok(await evaluate("window.sawHandover"));
        assert.equal(await evaluate("window.attempts"), 1);
        return { reads, routingErrors: 0, switchProbeGapMs: gap,
          browserRecoveryMs: Math.max(0, event.at - switched) };
      }
    }
    await delay(15);
  }
  throw new Error("Stopped before recovery");
}

try {
  await observe();
} finally {
  if (socket?.readyState === WebSocket.OPEN) {
    await Promise.race([command("Browser.close").catch(() => {}), delay(1500)]);
    socket.close();
  }
  if (child.exitCode === null) {
    await Promise.race([once(child, "exit"), delay(2000)]);
    if (child.exitCode === null) child.kill();
  }
}
