// Lens uses origin-relative API routes. Keep navigation on the selected Canai board.
(() => {
  const root = location.pathname;
  const send = window.fetch.bind(window);
  window.fetch = (input, options) => {
    const url = new URL(input instanceof Request ? input.url : input, location.href);
    if (url.origin !== location.origin) return Promise.reject(new Error("Local reads only"));
    if (url.pathname === "/api/ui-log") return Promise.resolve(new Response("{}"));
    if (url.pathname === "/rpc" || url.pathname.startsWith("/api/")) {
      url.pathname = root + url.pathname.slice(1);
    }
    if (!url.pathname.startsWith(root)) return Promise.reject(new Error("Outside this board"));
    return send(input instanceof Request ? new Request(url, input) : url, options);
  };
  for (const method of ["pushState", "replaceState"]) {
    const update = history[method].bind(history);
    history[method] = (state, title, target) => {
      const url = new URL(target || location.href, location.href);
      url.pathname = root;
      update(state, title, url);
    };
  }
})();
