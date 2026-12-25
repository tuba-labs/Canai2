// Partition both rendered views and investigation history. Never use a session cookie or form token.
export function displayWorker() {
  const name = document.getElementById("restart-notice")?.dataset.displayScope;
  if (!name) throw new Error("Missing display scope");
  return new SharedWorker(new URL("./investigation-worker.js?v=5", import.meta.url), { name });
}
