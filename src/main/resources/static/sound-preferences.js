export const preferences = "canai.sounds.preference.";
export const tones = {
  investigation_answer: "Rising chime",
  ticket_goes_need_input: "Falling chime",
  ticket_goes_manual_test: "Three notes",
  deploy_now: "Electronic pulse"
};

export function settings(storage) {
  const result = { enabled: storage.getItem(preferences + "enabled") === "true" };
  for (const type of Object.keys(tones)) {
    result[type] = storage.getItem(preferences + type) !== "false";
  }
  return result;
}

export function boardPreferences(board) {
  return "canai.sounds.board." + board + ".";
}

// Keep each choice independent so two tabs editing different events cannot
// overwrite one another. A clip and its display name share one atomic write.
export function boardSound(storage, board, type) {
  const value = storage.getItem(boardPreferences(board) + type);
  if (!value) return type;
  if (value === "off" || Object.hasOwn(tones, value)) return value;
  const clip = JSON.parse(value);
  if (typeof clip?.audio !== "string" || typeof clip.name !== "string") {
    throw new Error("Invalid sound");
  }
  return clip;
}

export function notificationTone(storage, board, type) {
  const current = settings(storage);
  if (!Object.hasOwn(tones, type) || !current.enabled || !current[type]
      || storage.getItem(boardPreferences(board) + "muted") === "true") return;
  const sound = boardSound(storage, board, type);
  if (sound !== "off") return sound;
}
