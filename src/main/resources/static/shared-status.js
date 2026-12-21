// Only background status reads participate. Session checks and tokens stay in their tab.
export function sharedStatus(read, receive) {
  let channel;
  let locks;
  let missed = false;
  try {
    locks = window.navigator?.locks;
    if (!locks || !window.BroadcastChannel) return read;
    channel = new window.BroadcastChannel("canai-status");
    channel.onmessage = ({ data }) => {
      missed = false;
      receive(data);
    };
  } catch {
    return read;
  }

  return async () => {
    // A suspended, closed or isolated peer must not prevent local recovery.
    if (!channel || missed) {
      missed = false;
      return read();
    }
    try {
      return await locks.request("canai-status", { ifAvailable: true }, async lock => {
        if (!lock) {
          missed = true;
          return null;
        }
        const result = await read();
        try { channel.postMessage(result); }
        catch {
          channel.close();
          channel = null;
        }
        return result;
      });
    } catch {
      return read();
    }
  };
}
