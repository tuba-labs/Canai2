import assert from "node:assert/strict";
import { unlinkSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { setTimeout as delay } from "node:timers/promises";

export async function checkDeploymentControls({ command, evaluate, directory }) {
  async function waitFor(expression, seconds = 25) {
    const deadline = Date.now() + seconds * 1000;
    while (!await evaluate(expression).catch(() => false)) {
      if (Date.now() > deadline) {
        const detail = await evaluate(`[location.pathname, document.title,
          document.querySelector("#deployment-status")?.innerText,
          document.querySelector("[role=alert]")?.innerText]`);
        throw new Error("Expected " + expression + " on " + JSON.stringify(detail));
      }
      await delay(120);
    }
  }

  async function open(path, selector) {
    await evaluate(`location.href = "${path}"`);
    await waitFor(`location.pathname === "${path}" && document.readyState === "complete"
      && document.querySelector("${selector}")?.getClientRects().length`);
  }

  async function capture(file, selector) {
    const output = process.env.CANAI_FIXTURE_CAPTURES;
    if (!output) return;
    assert.equal(await evaluate("document.documentElement.dataset.theme"), "dark");
    assert.equal(await evaluate("getComputedStyle(document.documentElement).colorScheme"), "dark");
    const clip = await evaluate(`(() => {
      const rects = Array.from(document.querySelectorAll("${selector}"),
        node => node.getBoundingClientRect());
      const x = Math.min(...rects.map(r => r.left)) - 8;
      const y = Math.min(...rects.map(r => r.top)) - 8;
      return { x: x + scrollX, y: y + scrollY,
        width: Math.max(...rects.map(r => r.right)) - x + 8,
        height: Math.max(...rects.map(r => r.bottom)) - y + 8, scale: 2 };
    })()`);
    const data = await command("Page.captureScreenshot", { clip, captureBeyondViewport: true });
    writeFileSync(join(output, file + ".png"), Buffer.from(data, "base64"));
  }

  await command("Emulation.setDeviceMetricsOverride",
    { width: 1540, height: 1000, deviceScaleFactor: 1, mobile: false });
  assert.ok(await evaluate(`(() => {
    const field = document.querySelector("#deploymentMinutes");
    const toggle = document.querySelector("#automaticDeployment");
    if (field.value !== "10" || toggle.checked || !toggle.offsetWidth || !field.offsetWidth) return false;
    const valid = ["", "0", "-1", "1.5"].every(value => {
      field.value = value;
      return !field.checkValidity();
    });
    field.value = "10";
    return valid && new FormData(field.form).get("deploymentMinutes") === "10";
  })()`));
  await open("/r/fixture/settings", "#testingBranch");
  assert.equal(await evaluate(`!!document.querySelector("#restartBehaviour") ||
    /Restart behaviour|Drain all work/.test(document.body.textContent)`), false);
  await open("/r/project/settings/hooks", "#deploymentMode");
  assert.ok(await evaluate(`(() => {
    const field = id => document.getElementById(id);
    const form = field("deploymentCommand").form;
    if (field("deploymentCommand").required || !field("showDeployNow").checked ||
        field("deploymentOnCron").checked ||
        field("deploymentOnMerge").checked || !field("deploymentCron").disabled) return false;
    field("deploymentOnMerge").click();
    field("deploymentOnCron").click();
    field("manualOnlyNew").click();
    field("deploymentCron").value = "2 2 * * *";
    field("deploymentCommand").value = "powershell.exe -File deploy.ps1";
    return field("deploymentCommand").required && field("manual-hook-schedule").offsetWidth > 0 &&
      ["deploymentOnMerge", "deploymentOnCron", "showDeployNow", "cronOnlyNew", "manualOnlyNew"]
        .every(key => new FormData(form).get(key) === "true");
  })()`));
  await evaluate('document.querySelector("#deploymentCron").form.requestSubmit()');
  await waitFor(`document.querySelector(".settings-saved") &&
    document.querySelector("#deploymentOnMerge").checked &&
    document.querySelector("#deploymentOnCron").checked &&
    document.querySelector("#deploymentCron").value === "2 2 * * *" &&
    document.querySelector("#manualOnlyNew").checked`);
  await capture("board-triggers", "[aria-labelledby=project-deployment-title]");
  await command("Emulation.setDeviceMetricsOverride",
    { width: 390, height: 844, deviceScaleFactor: 1, mobile: false });
  assert.ok(await evaluate(`document.documentElement.scrollWidth <= innerWidth`));
  await command("Emulation.setDeviceMetricsOverride",
    { width: 1540, height: 1000, deviceScaleFactor: 1, mobile: false });
  await open("/r/fixture/", "#deploy-now");
  await waitFor('!document.querySelector("#deploy-now").disabled');
  const status = 'document.querySelector("#deployment-status").innerText';
  const selected = 'document.querySelector("input[form=approve-tests]")';
  const click = 'document.querySelector("#deploy-now").click()';
  const idle = `!document.querySelector("#deploy-now").disabled &&
    document.querySelector("#deployment-progress").hidden &&
    document.querySelector("#actions-fixture .menu-deployment").hidden`;
  const release = 'document.querySelector("[aria-label=\\\"Release Candidate\\\"]").href';
  const originalRelease = await evaluate(release);
  const original = await evaluate(status);
  assert.match(original, /^Deployed /);
  assert.ok(await evaluate(`document.querySelector("#deploy-now").offsetHeight >=
    document.querySelector("[data-stage=MANUAL_TEST] .lane-icon").offsetHeight`));
  assert.equal(await evaluate(selected + ".checked"), false);
  // A live board refresh can replace the acknowledgement before the next browser poll.
  await evaluate(`(() => {
    const label = document.querySelector("#deployment-status");
    const observer = new MutationObserver(() => {
      if (label.textContent.includes("requested")) {
        window.deploymentRequested = true;
        observer.disconnect();
      }
    });
    observer.observe(label, { childList: true });
    ${click}; ${click};
  })()`);
  await waitFor("window.deploymentRequested");
  await waitFor(status + '.includes("failed")');
  assert.ok(await evaluate(idle));
  assert.equal(await evaluate(`performance.getEntriesByName(location.origin + "/r/fixture/deploy")
    .length`), 1);
  assert.equal(await evaluate(selected + ".checked"), false);
  unlinkSync(join(directory, "..", "fail-build"));
  await evaluate(selected + ".click()");
  const value = await evaluate(selected + ".value");
  const evidence = await evaluate(selected + ".dataset.revision");
  await evaluate(click);
  await waitFor(status + '.includes("underway")');
  assert.equal(await evaluate('document.querySelector("#deploy-now").disabled'), true);
  await evaluate(click);
  await evaluate('document.querySelector("[popovertarget=actions-fixture]").click()');
  await waitFor(`document.querySelector("#deployment-progress").offsetWidth &&
    document.querySelector("#actions-fixture progress").offsetWidth`);
  assert.ok(await evaluate(`(async () => {
    const counts = await (await fetch("/board-counts")).json();
    return counts.fixture.deploying && !counts.project.deploying;
  })()`));
  await capture("deploying", "[data-stage=MANUAL_TEST] .lane-toolbar");
  await capture("deployment-menu", "#actions-fixture");
  await evaluate('document.querySelector("#actions-fixture").hidePopover()');
  await waitFor(status + '.startsWith("Deployed ") && ' + status + ' !== ' + JSON.stringify(original), 65);
  assert.ok(await evaluate(idle));
  assert.equal(await evaluate(selected + ".checked"), true);
  assert.equal(await evaluate(selected + ".value"), value);
  assert.equal(await evaluate(selected + ".dataset.revision"), evidence);
  assert.equal(await evaluate(release), originalRelease);
  assert.ok(await evaluate(`Array.from(document.querySelectorAll("#approve-tests button"))
    .every(button => !button.disabled) && !document.querySelector("#test-approval").open`));
  await capture("manual-test", "[data-stage=MANUAL_TEST]");
  await open("/r/project/settings/hooks", "#deploymentMode");
  assert.ok(await evaluate(`document.querySelector("#deploymentOnCron").checked &&
    document.querySelector("#deploymentOnMerge").checked &&
    document.querySelector("#manualOnlyNew").checked &&
    document.querySelector("#deploymentCron").value === "2 2 * * *" &&
    document.querySelector("#deploymentCommand").value === "powershell.exe -File deploy.ps1"`));
  await open("/settings", "#deploymentMinutes");
  await evaluate(`(() => {
    const field = document.querySelector("#deploymentMinutes");
    field.value = "1";
    document.querySelector("#automaticDeployment").click();
    field.form.requestSubmit();
  })()`);
  await waitFor('document.querySelector(".settings-saved") && document.querySelector("#automaticDeployment").checked');
  assert.equal(await evaluate('document.querySelector("#deploymentMinutes").value'), "1");
  await capture("deployment-settings",
    ".settings-row:is(:has(#automaticDeployment),:has(#deploymentMinutes)) > *");
  console.log("Browser checked deployment settings, manual failure, retry and selection after replacement.");
}
