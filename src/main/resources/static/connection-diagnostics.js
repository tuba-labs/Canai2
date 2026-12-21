// Keep URLs, response bodies, exceptions and request data out of the console.
export function connectionDiagnostics(operation) {
  let firstFailure;
  return {
    failed(start, status, reason) {
      const now = Date.now();
      firstFailure ??= now;
      console.warn(operation, reason, Number.isInteger(status) ? status : "", now - start, "ms");
    },
    recovered() {
      if (firstFailure === undefined) return;
      console.info(operation, "recovered after", Date.now() - firstFailure, "ms");
      firstFailure = undefined;
    }
  };
}
