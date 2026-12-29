import { disableFor } from "./button-state.js";
import { clearFieldError, showFieldError } from "./field-errors.js";
import { soundPlayer } from "./notification-audio.js";
import { boardPreferences, boardSound, preferences, settings, tones } from "./sound-preferences.js";

const section = document.getElementById("board-sounds");
const board = section.dataset.board;
const prefix = boardPreferences(board);
const mute = section.querySelector("#mute-board");
const scope = section.querySelector("#sound-scope");
const player = soundPlayer(window.AudioContext);
const rows = [...section.querySelectorAll(".board-sound")].map(soundRow);

function refresh() {
  try {
    const current = settings(localStorage);
    mute.checked = localStorage.getItem(prefix + "muted") === "true";
    scope.textContent = !window.AudioContext || !navigator.locks?.request
      ? "Notifications require Web Audio and Web Locks on HTTPS or localhost."
      : !current.enabled ? "Sounds are off. Use the speaker on the board to enable them."
      : mute.checked ? "Notifications are muted on this board. You can still preview sounds."
      : "Only events enabled in the board’s speaker menu play automatically.";
    for (const render of rows) render(current);
  } catch {
    scope.textContent = "Could not load sounds. Allow browser storage and reload this page.";
  }
}

function save(field, key, value) {
  clearFieldError(field);
  try {
    if (value === null) localStorage.removeItem(prefix + key);
    else localStorage.setItem(prefix + key, value);
    if (localStorage.getItem(prefix + key) !== value) throw new Error();
  } catch {
    showFieldError(field, "Could not save. Allow browser storage or free up space and try again.");
  }
  refresh();
}

function soundRow(row) {
  const select = row.querySelector("select");
  const type = select.id;
  const preview = row.querySelector("[data-preview]");
  const choose = row.querySelector("[data-choose]");
  const file = row.querySelector("input");
  const note = row.querySelector("p");
  select.add(new Option("Default · " + tones[type], type));
  select.add(new Option("Off", "off"));
  for (const [id, name] of Object.entries(tones)) {
    if (id !== type) select.add(new Option(name, id));
  }
  const custom = new Option("", "custom");
  select.add(custom);
  let checking = false;
  let playing = false;
  let sound;

  function render(current) {
    sound = boardSound(localStorage, board, type);
    custom.hidden = !sound.audio;
    custom.text = sound.name ?? "";
    select.value = sound.audio ? "custom" : sound;
    select.title = select.selectedOptions[0].text;
    note.hidden = !current.enabled || current[type];
    note.textContent = "Off in the speaker menu for all boards.";
    const unavailable = !window.AudioContext && "Web Audio is unavailable in this browser.";
    const busy = checking && "Checking the audio file…";
    select.disabled = checking;
    disableFor(choose, unavailable || busy);
    disableFor(preview, unavailable || busy || playing && "Playing the preview…"
      || sound === "off" && "Select a sound to preview it.");
  }

  select.onchange = () => {
    clearFieldError(choose);
    clearFieldError(preview);
    if (select.value !== "custom") save(select, type, select.value === type ? null : select.value);
  };
  choose.onclick = () => file.click();
  file.onchange = async () => {
    const clip = file.files[0];
    if (!clip) return;
    file.value = "";
    checking = true;
    clearFieldError(select);
    clearFieldError(choose);
    clearFieldError(preview);
    refresh();
    try {
      if (!/\.(mp3|wav)$/i.test(clip.name) || clip.size > 256 * 1024) throw new Error();
      const bytes = await clip.arrayBuffer();
      const audio = btoa(Array.from(new Uint8Array(bytes), byte => String.fromCharCode(byte)).join(""));
      await player.decode(bytes);
      save(choose, type, JSON.stringify({ name: clip.name, audio }));
    } catch {
      showFieldError(choose, "Choose a playable MP3 or WAV up to 5 seconds and 256 KiB.");
    } finally {
      checking = false;
      refresh();
      choose.focus();
    }
  };
  preview.onclick = async () => {
    clearFieldError(preview);
    playing = true;
    refresh();
    const selected = sound;
    try {
      await player.play(selected, await player.prepare(selected));
    } catch {
      showFieldError(preview, "Could not play this sound. Allow audio and try again.");
    } finally {
      playing = false;
      refresh();
    }
  };
  return render;
}

mute.onchange = () => save(mute, "muted", mute.checked ? "true" : null);
window.addEventListener("storage", ({ key }) => {
  if (!key || key.startsWith(prefix) || key.startsWith(preferences)) refresh();
});
window.addEventListener("pageshow", refresh);
refresh();
