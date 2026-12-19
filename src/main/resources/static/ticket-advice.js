import { mutate } from "./restart.js";
import { bindAdvice } from "./advice-chat.js";

for (const panel of document.querySelectorAll("[data-advice]")) {
  bindAdvice(panel, mutate);
}
