import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { once } from "node:events";
import { existsSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { promisify } from "node:util";

const browser = process.env.CHROME_BIN || [
  "C:/Program Files/Google/Chrome/Application/chrome.exe",
  "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
  "/usr/bin/google-chrome", "/usr/bin/chromium",
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
].find(existsSync);
const page = "/r/fixture/?filter=open";
const endpoint = "/r/fixture/tickets/todo-actions";

function boardTemplate(name) {
  const template = new URL("../../main/resources/templates/board/" + name + ".html", import.meta.url);
  return readFileSync(template, "utf8");
}

const tabTemplate = /<div class="board-tab"[\s\S]*?(?=<div class="board-tab board-add-group")/;

function boardTab(id, name) {
  return boardTemplate("../layout").match(tabTemplate)[0]
    .replace(/<img[\s\S]*?>/, "")
    .replace('th:attr="popovertarget=|actions-${entry.id}|"', 'popovertarget="actions-' + id + '"')
    .replace('th:id="|actions-${entry.id}|"', 'id="actions-' + id + '"')
    .replaceAll('<a target="_blank"', '<a href="#" target="_blank"')
    .replace('<a th:href', '<a href="/r/' + id + '/" th:href')
    .replace('th:text="${entry.name}"></span>', '>' + name + '</span>')
    .replace('th:attr="data-counts=${entry.id}"', 'data-counts="' + id + '"');
}

function boardHeader() {
  const layout = boardTemplate("../layout");
  return layout.slice(layout.indexOf('<header'), layout.indexOf('<div id="board-warning"'))
    .replace(tabTemplate,
      boardTab("a", "Long".repeat(30)) + boardTab("b", "Beta") + boardTab("c", "Gamma"))
    .replace('th:href="@{/boards/new}"', 'href="/boards/new"') + "</header>";
}

function fixture(posts, file, width) {
  let html = readFileSync(new URL(file, import.meta.url), "utf8");
  if (file === "board-tabs.html") {
    const header = boardHeader().replace('<div class="board-tab board-add-group"',
      '<script>window.partial = inspectTabs(); document.currentScript.remove()</script>$&');
    html = html.replace("<!-- header -->", header);
  }
  if (file === "board-counts.html") {
    html = html.replace("<!-- tab -->", boardTab("export", "Delivery"));
  }
  if (file === "board-tooltip.html") {
    const layout = boardTemplate("../layout");
    const toggle = layout.match(/<button [^>]*id="ticket-tooltip-toggle"[\s\S]*?<\/button>/);
    html = html.replace("<!-- toggle -->", toggle[0]);
  }
  if (file === "responsive.html") {
    const setup = boardTemplate("settings").match(/<dl class="settings-row">[\s\S]*?<\/dl>/);
    html = html.replace("<!-- setup -->", setup[0]);
  }
  if (file === "engine-choices.html" || file === "responsive.html") {
    const rewrite = boardTemplate("ticket/register")
      .match(/<dialog id="ticket-rewrite-review"[\s\S]*?<\/dialog>/);
    html = html.replace("<!-- rewrite -->", rewrite[0]);
  }
  if (file === "ticket-conversation.html") {
    const tabs = boardTemplate("../fragments/ticket-history").match(/<nav[\s\S]*?<\/nav>/)[0]
      .replace(/(id="history-tab"[^>]*>)/, "$1AI history (1)");
    const view = boardTemplate("../fragments/ticket-feedback")
      .match(/<section th:fragment="comments"[\s\S]*?<\/section>/)[0]
      .replace(/<p th:if="[^"]+" role="alert">.*?<\/p>/, "")
      .replace(/<article[\s\S]*?<\/article>/, "")
      .replace(/<p th:replace=.*?<\/p>/, "")
      .replace(/<th:block th:replace=[\s\S]*?<\/th:block>/, () => {
        const source = boardTemplate("../fragments/markdown");
        return source.slice(source.indexOf('<div class="markdown-workspace"'), source.indexOf("<script"))
          .replace('<th:block th:replace="${input}"></th:block>',
            '<textarea class="markdown-source" id="ticket-comment" name="comment" rows="3"></textarea>')
          .replace(/<div th:replace=.*?<\/div>/, '<div class="markdown-content"></div>');
      });
    html = html.replace("<!-- ticket -->", tabs + view);
  }
  if (file === "investigation-progress.html") {
    const view = boardTemplate("investigation");
    html = html.replace("<!-- conversation -->", view.slice(view.indexOf('<header class="chat-heading">'),
      view.indexOf('<dialog th:if="${canAddContext}"')));
  }
  if (file === "dashboard.html") {
    const view = boardTemplate("dashboard");
    html = html.replace("<!-- dashboard -->", view.slice(view.indexOf("<main"), view.indexOf("</main>") + 7));
  }
  if (file === "ticket-editors.html") {
    const quick = boardTemplate("../fragments/tickets")
      .match(/<template id="quick-register-template">[\s\S]*?<\/template>/);
    html = html.replace("<!-- quick registration -->", quick[0]);
  }
  if (file === "knowledge-reviews.html") {
    const audit = boardTemplate("../fragments/knowledge-audit");
    html = html.replace("<!-- decision -->", audit.match(/<dialog id="audit-decision"[\s\S]*?<\/dialog>/)[0]);
  }
  if (file === "proposal-queue.html") {
    const queue = boardTemplate("../fragments/proposal-queue");
    html = html.replace("<!-- queue -->", queue.slice(queue.indexOf("<section"), queue.indexOf("</body>")));
  }
  if (file === "summary-review.html") {
    const review = boardTemplate("../fragments/summary-review");
    html = html.replace("<!-- review -->", review.match(/<template[\s\S]*?<\/template>/)[0]);
  }
  if (file === "suggestions.html") {
    const card = boardTemplate("investigation").match(/<template id="ticket-proposal"[\s\S]*?<\/template>/);
    html = html.replace("<!-- card -->", card[0]);
  }
  if (file === "investigation-controls.html" || file === "product-decisions.html") {
    const view = boardTemplate("investigation");
    const knowledge = boardTemplate("../fragments/knowledge");
    const text = knowledge.slice(knowledge.indexOf('<div class="settings-row knowledge-editor"'),
      knowledge.indexOf('<section th:fragment="categories"'))
      .replace('th:attr="data-fact-limit=${factLimit},data-force-fact=${forced}"',
        'data-fact-limit="10" data-force-fact="false"');
    const rewrite = knowledge.slice(knowledge.indexOf('<div th:fragment="rewrite('),
      knowledge.indexOf('<div class="settings-row knowledge-editor"'))
      .replace('th:data-rewrite-url="${url}"', 'data-rewrite-url="/knowledge/proposals"');
    html = html.replace("<!-- dialogs -->", view.slice(view.indexOf('<dialog th:if="${canAddContext}"'),
      view.indexOf('<template id="ticket-proposal"')))
      .replace(/<div th:replace="~\{fragments\/knowledge :: text.*<\/div>/, text)
      .replace(/<div th:replace="~\{fragments\/knowledge :: rewrite.*<\/div>/, rewrite);
  }
  const finished = Promise.withResolvers();
  if (file === "board-return.html") {
    const board = readFileSync(new URL("board-pause.html", import.meta.url), "utf8");
    html = board.slice(0, board.indexOf('<script type="module">')) + html;
  }
  if (file === "board-pause.html" || file === "board-return.html") {
    const layout = boardTemplate("../layout");
    const notice = layout.match(/<div id="board-warning"[\s\S]*?<\/div>/)[0];
    html = html.replace("<!-- notice -->",
      notice.replace(/th:data-url="[^"]+"/, 'data-url="/r/fixture/"'));
    if (width === 390 || width === 1100) {
      html = html.replace("<main ", '<main data-resume="true" ');
    }
  }
  const server = createServer(async (request, response) => {
    const url = request.url;
    if (url === "/wait-for-dialogs") {
      // Keep load pending through real animation frames. Virtual time can finish
      // before Chrome delivers the close events of successive modal dialogs.
      const timeout = setTimeout(finished.resolve, 5000);
      await finished.promise;
      clearTimeout(timeout);
      response.writeHead(204).end();
    } else if (url.startsWith("/files/")) {
      const width = url.includes("thumbnail") ? 480 : 1600;
      response.writeHead(200, { "Content-Type": "image/svg+xml" }).end(
        `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="900"/>`);
    } else if (url === "/dialogs-finished") {
      finished.resolve();
      response.writeHead(204).end();
    } else if (request.method === "POST") {
      let body = "";
      for await (const chunk of request) body += chunk;
      posts.push({ url, data: new URLSearchParams(body), guard: request.headers["x-canai-form"] });
      if (url.endsWith("/creation/order")) {
        response.writeHead(204).end();
      } else if (url === "/conflict") {
        response.writeHead(409).end('<p role="alert">The ticket changed.</p>');
      } else if (url === "/validation") {
        response.writeHead(400, { "Content-Type": "text/html" }).end(`
          <p role="alert" class="board-form-error">Unrelated warning</p>
          <form id="other"><p class="field-error" data-error-for="limit">Wrong form</p></form>
          <form id="editor" method="post" action="/validation">
            <p role="alert">Informational warning</p>
            <input name="branch" aria-invalid="true" aria-describedby="branch-error">
            <p class="field-error" id="branch-error">Choose another branch.</p>
            <div class="settings-control">
              <input name="limit" value="999">
              <p class="field-error">Enter a smaller number.</p>
            </div>
            <p class="board-form-error">The changes were declined.</p>
          </form>`);
      } else {
        response.writeHead(200, { "X-Canai-Location": page }).end();
      }
    } else if (url === "/viewport" && width) {
      // Chrome can clamp the outer window size. Set the content viewport explicitly.
      response.writeHead(200, { "Content-Type": "text/html" }).end(`
        <iframe src="${page}" width="${width}" height="840"></iframe><output></output>
        <script>
          const frame = document.querySelector("iframe");
          frame.onload = () => {
            const result = frame.contentDocument.querySelector("output");
            const update = () => {
              document.documentElement.dataset.width = frame.contentWindow.innerWidth;
              document.querySelector("output").textContent = result.textContent;
            };
            new MutationObserver(update).observe(result, { childList: true });
            update();
          };
        </script>`);
    } else if (file === "board-tabs.html" && (url === "/r/b/" || url === "/r/b/?blocked")) {
      const block = url.endsWith("?blocked")
        ? '<script>Object.defineProperty(window, "localStorage", { get() { throw new DOMException(); } });</script>'
        : "";
      response.writeHead(200, { "Content-Type": "text/html" }).end(
        '<!doctype html><meta charset="utf-8"><link rel="stylesheet" href="/app.css">' + block + boardHeader());
    } else if (url === page) {
      response.writeHead(200, { "Content-Type": "text/html" }).end(html);
    } else if (url === "/status" || url === "/session") {
      response.writeHead(200, { "X-Canai-Token": "renewed" }).end(JSON.stringify({
        status: { phase: "NORMAL", instance: "fixture" }, heading: "", detail: ""
      }));
    } else if (url === "/app.css" || url === "/dashboard.css" || /^\/[a-z-]+\.js$/.test(url)) {
      const file = new URL("../../main/resources/static" + url, import.meta.url);
      const type = url.endsWith(".css") ? "text/css" : "text/javascript";
      response.writeHead(200, { "Content-Type": type }).end(readFileSync(file));
    } else {
      response.writeHead(404).end();
    }
  });
  return { server, waitForDialogs: html.includes('src="/wait-for-dialogs"') };
}

async function runBrowser(t, file, posts, width) {
  const { server, waitForDialogs } = fixture(posts, file, width);
  server.listen(0, "127.0.0.1");
  t.after(() => server.close());
  await once(server, "listening");
  const profile = mkdtempSync(join(tmpdir(), "canai-forms-"));
  t.after(() => rmSync(profile, { recursive: true, force: true, maxRetries: 3 }));
  const { stdout } = await promisify(execFile)(browser, [
    "--headless=new", "--no-first-run", "--disable-background-networking", "--disable-extensions",
    "--user-data-dir=" + profile, "--dump-dom", "--window-size=800,840",
    ...(waitForDialogs ? [] : ["--virtual-time-budget=5000"]),
    "http://127.0.0.1:" + server.address().port + (width ? "/viewport" : page)
  ], { windowsHide: true, timeout: 30000 });
  return stdout;
}

const options = { skip: browser ? false : "Set CHROME_BIN to Chrome, Chromium or Edge" };

for (const width of [360, 1050]) {
  const transport = width === 360 ? "polling" : "live updates";
  test("returning to a board with " + transport, options, async t => {
    const stdout = await runBrowser(t, "board-return.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("Product split drafts and deletion confirmations at " + width, options, async t => {
    const stdout = await runBrowser(t, "product-decisions.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("Knowledge summary decisions and retries at " + width, options, async t => {
    const stdout = await runBrowser(t, "summary-review.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("board tabs keep visibility and order at " + width, options, async t => {
    const stdout = await runBrowser(t, "board-tabs.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("board asterisk follows important events at " + width, options, async t => {
    const stdout = await runBrowser(t, "board-counts.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("board ticket tooltips show the whole description at " + width, options, async t => {
    const stdout = await runBrowser(t, "board-tooltip.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });
}

for (const [width, scenario] of [[360, "tab return"], [1050, "typing"], [390, "cold open"],
    [1100, "cached reload"]]) {
  test("paused board recovers automatically on " + scenario, options, async t => {
    const posts = [];
    const stdout = await runBrowser(t, "board-pause.html", posts, width);
    assert.match(stdout, /<output>Passed<\/output>/);
    assert.deepEqual(posts, []);
  });
}

test("Dashboard groups locally, inspects selected hours and identifies invalid UTC dates", options, async t => {
  const stdout = await runBrowser(t, "dashboard.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("Product proposals stage edits and isolate failed decisions", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "proposal-queue.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("Dreaming advances only after acceptance and keeps category destinations distinct", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "knowledge-reviews.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("Investigation dialogs preserve context and ticket drafts", options, async t => {
  const stdout = await runBrowser(t, "investigation-controls.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("suggestion decisions preserve per-type flags and wait for confirmation", options, async t => {
  const stdout = await runBrowser(t, "suggestions.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("deletion confirmations retain interview warnings and focus across polls", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "dialogs.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("ticket and Investigation interviews restore answers without duplicating fields", options, async t => {
  const stdout = await runBrowser(t, "interview-answers.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("ticket editors preserve conditional fields and safe template deletion", options, async t => {
  const stdout = await runBrowser(t, "ticket-editors.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("settings restore deployment and placeholder choices and target grouped errors", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "settings-controls.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("integration settings keep active choices and drafts on rejection", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "integration-settings.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("long controls, actions, progress and rewrite previews fit both themes", options, async t => {
  const stdout = await runBrowser(t, "responsive.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("engine choices preserve rewrites and independent pricing", options, async t => {
  const stdout = await runBrowser(t, "engine-choices.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("single choices keep native form semantics when the options change", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "single-choice.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts, []);
});

test("validation restores field focus and retains help and draft values", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "form-validation.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts.map(post => post.url), ["/validation", "/conflict"]);
  assert.equal(posts[0].data.get("limit"), "18");
  assert.equal(posts[0].data.get("branch"), "draft");
});

for (const width of [390, 1200]) {
  test("Image viewer keeps the original through refresh at " + width, options, async t => {
    const stdout = await runBrowser(t, "image-viewer.html", [], width);
    assert.match(stdout, /<output>Passed<\/output>/);
  });

  test("Ticket conversation at " + width, options, async t => {
    const stdout = await runBrowser(t, "ticket-conversation.html", [], width);
    assert.match(stdout, new RegExp('data-width="' + width + '"'));
    assert.match(stdout, /<output>Passed<\/output>/);
  });
}

test("Send and live steering guard delivery and preserve unconfirmed drafts", options, async t => {
  const stdout = await runBrowser(t, "investigation-progress.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("Phone investigation tool permissions", options, async t => {
  const stdout = await runBrowser(t, "investigation-progress.html", [], 375);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("unsafe submissions lock navigation until completion or confirmed background execution", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "request-progress.html", posts);
  assert.match(stdout, /<output>Passed<\/output>/);
  assert.deepEqual(posts.map(post => post.data.get("command")), ["APPROVE"]);
  assert.ok(posts[0].url.endsWith("/creation/order"));
  assert.equal(posts[0].data.get("revision"), "revision");
  assert.equal(posts[0].data.get("version"), "one");
});

test("streams keep estimates modal until failure or explicit cancellation", options, async t => {
  const stdout = await runBrowser(t, "stream-progress.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("button hints explain pauses and recover with the service", options, async t => {
  const stdout = await runBrowser(t, "restart-buttons.html", []);
  assert.match(stdout, /<output>Passed<\/output>/);
});

test("guarded submissions preserve To do selections, overrides and fallbacks", options, async t => {
  const posts = [];
  const stdout = await runBrowser(t, "restart-forms.html", posts);
  assert.deepEqual(posts.map(post => post.url),
    [endpoint, endpoint, endpoint, "/override", page, page, "/report", "/conflict"]);
  const download = posts.find(post => post.url === "/report");
  assert.equal(download.guard, undefined);
  assert.equal(download.data.get("download"), "true");
  const actions = ["READY", "UNREADY", "DELETE"];
  for (const [index, action] of actions.entries()) {
    const { data, guard } = posts[index];
    assert.equal(guard, "1");
    assert.equal(data.get("ticketToken"), "renewed");
    assert.deepEqual(data.getAll("action"), [action]);
    assert.deepEqual(data.getAll("selected"), ["CA-261221-AAAAAA:2", "CA-261221-CCCCCC:7"]);
  }
  assert.match(stdout, /data-submit-error[^>]*>The ticket changed\.<\/p>/);
  assert.doesNotMatch(stdout, /Check your entries and try again/);
});
