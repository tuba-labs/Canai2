'use strict';

const fs = require('node:fs');
const {DeviceState, Failure, ensure} = require('./state.cjs');
const {encrypt} = require('./crypto.cjs');

function retryAt(header, body) {
  const now = Date.now();
  const date = /^\d+$/.test(header) ? now + Number(header) * 1000 : Date.parse(header);
  return Math.max(now + (Number.isSafeInteger(body?.retry_after_ms) ? body.retry_after_ms : 5000),
    Number.isSafeInteger(date) ? date : 0);
}

function client(state, transport) {
  const {homeserver, accessToken} = state.profile;
  return async (endpoint, method = 'GET', data, denied = 'PERMISSION') => {
    let response;
    let body;
    try {
      response = await transport(homeserver + '/_matrix/client/v3/' + endpoint, {
        method, redirect: 'error', signal: AbortSignal.timeout(15000),
        headers: {Authorization: 'Bearer ' + accessToken, 'Content-Type': 'application/json'},
        body: data && JSON.stringify(data)
      });
      body = await response.json().catch(() => null);
    } catch {
      throw new Failure('NETWORK');
    }
    const status = response.status;
    if (status === 429 || body?.errcode === 'M_LIMIT_EXCEEDED') {
      const until = retryAt(response.headers.get('retry-after'), body);
      state.save('retryAt', until);
      throw new Failure('LIMIT', until);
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

async function inspect(api, state, {room, sender, device}, base) {
  const identity = await api('account/whoami', 'GET', null, 'AUTH');
  ensure(identity.user_id === sender && identity.device_id === device, 'AUTH');
  const events = await api(base + '/state', 'GET', null, 'MEMBERSHIP');
  ensure(Array.isArray(events) && events.some(e => e.type === 'm.room.create'), 'ROOM');
  const members = events.filter(e => e.type === 'm.room.member' && e.content?.membership === 'join')
    .map(e => e.state_key);
  ensure(members.includes(sender), 'MEMBERSHIP');
  const encryption = events.find(e => e.type === 'm.room.encryption');
  state.room(room, encryption);
  const type = encryption ? 'm.room.encrypted' : 'm.room.message';
  const levels = events.find(e => e.type === 'm.room.power_levels')?.content;
  if (levels) {
    const own = levels.users?.[sender] ?? levels.users_default ?? 0;
    const needed = levels.events?.[type] ?? levels.events_default ?? 0;
    ensure(Number(own) >= Number(needed), 'PERMISSION');
  }
  return {type, members};
}

async function checkParent(api, base, parent, {room, sender}) {
  const event = await api(base + '/event/' + encodeURIComponent(parent), 'GET', null, 'PARENT');
  ensure(event.event_id === parent && event.room_id === room && event.sender === sender
    && ['m.room.message', 'm.room.encrypted'].includes(event.type), 'PARENT');
  ensure(!event.unsigned?.redacted_because, 'MISSING_PARENT');
  ensure(event.content?.body || event.content?.ciphertext, 'PARENT');
}

async function send({destination, transaction, body, parent}, state, transport) {
  const api = client(state, transport);
  const base = 'rooms/' + encodeURIComponent(destination.room);
  const {type, members} = await inspect(api, state, destination, base);
  const marker = 'attempt-' + transaction;
  const attempted = state.read(marker);
  // After a lost PUT acknowledgement the parent might have changed. Recover the same
  // transaction on the same endpoint before considering a standalone replacement.
  if (attempted) {
    ensure(attempted === type, 'ROOM');
  } else if (parent) {
    await checkParent(api, base, parent, destination);
  }
  const content = {msgtype: 'm.text', body};
  if (parent) content['m.relates_to'] = {'m.in_reply_to': {event_id: parent}};
  const encrypted = type === 'm.room.encrypted';
  if (!encrypted) {
    // Recheck immediately before sending. Only a Matrix state-key miss permits plaintext.
    const current = await api(base + '/state/m.room.encryption', 'GET', null, 'ROOM');
    if (current) {
      state.room(destination.room, {content: current});
      throw new Failure('ROOM');
    }
  }
  const payload = encrypted ? await encrypt(api, state, destination, members, content) : content;
  state.save(marker, type);
  let result;
  try {
    result = await api(base + '/send/' + type + '/' + transaction, 'PUT', payload);
  } catch (error) {
    if (!attempted && error instanceof Failure && error.code !== 'NETWORK') state.remove(marker);
    throw error;
  }
  ensure(typeof result.event_id === 'string' && /^\$\S{1,1024}$/.test(result.event_id), 'NETWORK');
  for (const secret of [state.profile.accessToken, state.profile.passphrase]) {
    ensure(!secret || !result.event_id.includes(secret), 'NETWORK');
  }
  state.remove(marker);
  return {code: encrypted ? 'ENCRYPTED' : 'PLAIN', event: result.event_id};
}

async function run(request, root = process.cwd(), transport = fetch) {
  try {
    const state = new DeviceState(root, request.destination, request.managed);
    return await send(request, state, transport);
  } catch (error) {
    return error instanceof Failure ? {code: error.code, retryAt: error.retryAt} : {code: 'SETUP'};
  }
}

if (require.main === module) {
  process.umask(0o077);
  run(JSON.parse(fs.readFileSync(0, 'utf8'))).then(reply => process.stdout.write(JSON.stringify(reply)));
}
module.exports = {run};
