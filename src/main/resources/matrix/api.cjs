'use strict';

const {Failure, ensure} = require('./state.cjs');

function retryAt(header, body) {
  const now = Date.now();
  const date = /^\d+$/.test(header) ? now + Number(header) * 1000 : Date.parse(header);
  return Math.max(now + (Number.isSafeInteger(body?.retry_after_ms) ? body.retry_after_ms : 5000),
    Number.isSafeInteger(date) ? date : 0);
}

function client(state, transport, connecting = false) {
  const {homeserver, accessToken} = state.profile;
  return async (endpoint, method = 'GET', data, denied = 'PERMISSION') => {
    let response;
    let body;
    try {
      response = await transport(homeserver + '/_matrix/client/v3/' + endpoint, {
        method, redirect: 'error', signal: AbortSignal.timeout(15000),
        headers: {'Content-Type': 'application/json',
          ...(accessToken ? {Authorization: 'Bearer ' + accessToken} : {})},
        body: data && JSON.stringify(data)
      });
      body = await response.json().catch(() => null);
    } catch (error) {
      if (connecting) {
        if (/redirect/i.test(error.cause?.message)) throw new Failure('REDIRECT');
        if (/CERT|TLS|SSL|ISSUER|SELF_SIGNED/.test(error.cause?.code)) throw new Failure('TLS');
      }
      throw new Failure('NETWORK');
    }
    const status = response.status;
    if (status === 429 || body?.errcode === 'M_LIMIT_EXCEEDED') {
      const until = retryAt(response.headers.get('retry-after'), body);
      state.save?.('retryAt', until);
      throw new Failure('LIMIT', until);
    }
    if (status >= 300 && status < 400) throw new Failure(connecting ? 'REDIRECT' : 'REJECTED');
    if (endpoint === 'login' && status >= 400 && status < 500) {
      throw new Failure(method === 'POST' ? 'PASSWORD' : 'UNSUPPORTED');
    }
    if (status === 401 || body?.errcode === 'M_UNKNOWN_TOKEN') throw new Failure('AUTH');
    if (status === 403) throw new Failure(denied);
    if (status >= 500 || status === 408) throw new Failure('NETWORK');
    if (status === 404 && body?.errcode === 'M_NOT_FOUND') {
      if (denied === 'ROOM') return null;
      throw new Failure(denied === 'PARENT' ? 'MISSING_PARENT' : denied);
    }
    ensure(response.ok, 'REJECTED');
    ensure(body && typeof body === 'object', 'NETWORK');
    return body;
  };
}

async function inspect(api, state, {room, sender, device}, base, mismatch = 'AUTH') {
  const identity = await api('account/whoami', 'GET', null, 'AUTH');
  ensure(identity.user_id === sender && identity.device_id === device, mismatch);
  if (!room) return {};
  const events = await api(base + '/state', 'GET', null, 'MEMBERSHIP');
  ensure(Array.isArray(events) && events.some(e => e.type === 'm.room.create'), 'ROOM');
  const members = events.filter(e => e.type === 'm.room.member' && e.content?.membership === 'join')
    .map(e => e.state_key);
  ensure(members.includes(sender), 'MEMBERSHIP');
  const encryption = events.find(e => e.type === 'm.room.encryption');
  state.room?.(room, encryption);
  const type = encryption ? 'm.room.encrypted' : 'm.room.message';
  const levels = events.find(e => e.type === 'm.room.power_levels')?.content;
  if (levels) {
    const own = levels.users?.[sender] ?? levels.users_default ?? 0;
    const needed = levels.events?.[type] ?? levels.events_default ?? 0;
    ensure(Number(own) >= Number(needed), 'PERMISSION');
  }
  return {type, members, encryption};
}

module.exports = {client, inspect};
