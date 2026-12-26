import { disableFor } from "./button-state.js";
import { soundPlayer } from "./notification-audio.js";

const preferences = "canai.sounds.preference.";
const historyKey = "canai.sounds.history";
const limit = 512;
const types = ["investigation_answer", "ticket_goes_need_input", "ticket_goes_manual_test"];
const unavailable = "Sounds unavailable. Allow browser storage and Web Locks on this site.";
const blocked = "Could not play audio in this tab. Allow audio and try Preview.";

class PlaybackError extends Error {}

function settings(storage) {
  const result = { enabled: storage.getItem(preferences + "enabled") === "true" };
  for (const type of types) result[type] = storage.getItem(preferences + type) !== "false";
  return result;
}

function historyEntries(storage) {
  const entries = JSON.parse(storage.getItem(historyKey) ?? "[]");
  if (!Array.isArray(entries) || entries.some(entry => typeof entry.id !== "string"
      || typeof entry.played !== "boolean")) throw new Error("Invalid sound history");
  return entries;
}

function alreadyPlayed(storage, id) {
  return historyEntries(storage).some(entry => entry.id === id && entry.played);
}

// Reserve under the exclusive lock. If the tab dies or the final write fails,
// other tabs still skip the uncertain event. Release it on a playback failure.
async function playOnce(storage, id, play) {
  const history = historyEntries(storage);
  if (history.some(entry => entry.id === id)) return false;
  const recent = history.slice(1 - limit);
  function save(entries) {
    const value = JSON.stringify(entries);
    storage.setItem(historyKey, value);
    if (storage.getItem(historyKey) !== value) throw new Error("History unavailable");
  }
  save([...recent, { id, played: false }]);
  try {
    await play();
  } catch (cause) {
    save(history);
    throw new PlaybackError(blocked, { cause });
  }
  save([...recent, { id, played: true }]);
  return true;
}

export function notificationSounds(browser, player, render) {
  let storage;
  let locks;
  let warning = "";

  function disable(message = unavailable) {
    storage = null;
    render({ enabled: false }, message, true);
  }

  function refresh() {
    try {
      locks = browser.navigator.locks;
      if (!locks?.request) {
        return disable("Sounds unavailable. Web Locks require a supported browser and HTTPS or localhost.");
      }
      if (!browser.AudioContext) return disable("Sounds unavailable. Web Audio is required.");
      storage = browser.localStorage;
      const current = settings(storage);
      if (!current.enabled) warning = "";
      render(current, warning);
    } catch {
      disable();
    }
  }

  async function preview(type) {
    if (!storage) return;
    try {
      await player.prepare();
      await player.play(type);
      warning = "";
    } catch {
      warning = blocked;
    }
    refresh();
  }

  function change(name, checked) {
    try {
      storage.setItem(preferences + name, String(checked));
      if (storage.getItem(preferences + name) !== String(checked)) return disable();
      refresh();
      if (name === "enabled" && checked) {
        const current = settings(storage);
        return preview(types.find(type => current[type]) ?? types[0]);
      }
    } catch {
      disable();
    }
  }

  async function notify(board, type, subject, reference) {
    if (!storage) return;
    try {
      const current = settings(storage);
      if (!current.enabled || !current[type]) return;
      const id = JSON.stringify([board, type, subject, reference]);
      // A late board refresh can skip audio setup entirely. The locked check
      // still decides who may play, including when a reservation is in flight.
      if (alreadyPlayed(storage, id)) return;
      // A blocked tab must not hold up another tab capable of playing audio.
      try {
        await player.prepare();
      } catch (cause) {
        if (alreadyPlayed(storage, id)) return;
        throw new PlaybackError(blocked, { cause });
      }
      const played = await locks.request(historyKey, () => {
        const latest = settings(storage);
        if (!latest.enabled || !latest[type]) return;
        return playOnce(storage, id, () => player.play(type));
      });
      if (played && warning) {
        warning = "";
        refresh();
      }
    } catch (error) {
      if (!(error instanceof PlaybackError)) return disable();
      warning = blocked;
      refresh();
    }
  }

  browser.addEventListener("storage", event => {
    if (!event.key || event.key.startsWith(preferences)) refresh();
  });
  browser.addEventListener("pageshow", refresh);
  refresh();
  return { change, preview, notify };
}

export function setupSounds() {
  const button = document.getElementById("sound-settings");
  const dialog = document.getElementById("sounds");
  if (!button || !dialog) return () => {};
  function render(current, message, disabled) {
    const label = disabled ? "Sounds unavailable" : message ? "Sounds blocked"
      : current.enabled ? "Sounds on" : "Sounds off";
    button.setAttribute("aria-label", label);
    button.title = label;
    button.toggleAttribute("data-enabled", current.enabled);
    button.toggleAttribute("data-warning", !!message);
    dialog.querySelector('[role="status"]').textContent = message;
    for (const group of dialog.querySelectorAll("fieldset")) group.disabled = !!disabled;
    for (const input of dialog.querySelectorAll("input")) input.checked = !!current[input.name];
    for (const preview of dialog.querySelectorAll("[data-preview]")) {
      disableFor(preview, disabled ? message : !current.enabled && "Turn on sounds to preview them.");
    }
  }
  const sounds = notificationSounds(window, soundPlayer(window.AudioContext), render);
  button.hidden = false;
  button.onclick = () => dialog.showModal();
  dialog.onchange = event => sounds.change(event.target.name, event.target.checked);
  for (const preview of dialog.querySelectorAll("[data-preview]")) {
    preview.onclick = () => sounds.preview(preview.dataset.preview);
  }
  return sounds.notify;
}
