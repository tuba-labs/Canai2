const access = document.querySelector("[data-github-access]");

if (access) {
  const repository = document.getElementById("board-git");
  repository.addEventListener("input", () => {
    const url = new URL(access.href);
    url.searchParams.set("gitPath", repository.validity.valid ? repository.value.trim() : "");
    access.href = url.href;
  });

  access.addEventListener("click", (event) => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    const popup = window.open("about:blank", "_blank", "popup,width=960,height=760");
    if (popup) {
      event.preventDefault();
      popup.opener = null;
      popup.location.replace(access.href);
    }
  });
}
