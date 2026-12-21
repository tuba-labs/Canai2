const provider = document.querySelector("#bot-provider");
const token = document.querySelector("#token");

function showSetup() {
  document.querySelector("#discord-setup").hidden = provider.value !== "Discord";
  document.querySelector("#slack-setup").hidden = provider.value !== "Slack";
  token.value = "";
}

provider.addEventListener("change", showSetup);
token.form.addEventListener("formdata", () => { token.value = ""; });
showSetup();
