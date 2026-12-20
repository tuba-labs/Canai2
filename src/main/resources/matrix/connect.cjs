'use strict';

const fs = require('node:fs');
const {client, inspect} = require('./api.cjs');
const {Failure, ensure} = require('./state.cjs');
const {sdk} = require('./crypto.cjs');

async function login(request, transport) {
  const api = client({profile: {homeserver: request.homeserver}}, transport, true);
  const methods = await api('login');
  ensure(Array.isArray(methods.flows) && methods.flows.some(f => f?.type === 'm.login.password'),
    'UNSUPPORTED');
  const result = await api('login', 'POST', {
    type: 'm.login.password',
    identifier: {type: 'm.id.user', user: request.sender},
    password: request.password,
    device_id: request.device,
    initial_device_display_name: 'Canai notifications'
  });
  ensure(result.user_id === request.sender && result.device_id === request.device, 'IDENTITY');
  ensure(typeof result.access_token === 'string' && /^[!-~]+$/.test(result.access_token)
    && !result.access_token.includes(request.password), 'AUTH');
  return result.access_token;
}

async function connect(request, transport = fetch, loadSdk = sdk) {
  let created;
  try {
    ensure(Number(process.versions.node.split('.')[0]) >= 24, 'NODE');
    if (request.password) {
      created = await login(request, transport);
      request.password = '';
    }
    const profile = {...request, accessToken: created || request.accessToken};
    const api = client({profile}, transport, true);
    const base = 'rooms/' + encodeURIComponent(request.room);
    const {encryption} = await inspect(api, {}, profile, base, 'IDENTITY');
    if (encryption) {
      ensure(encryption.content?.algorithm === 'm.megolm.v1.aes-sha2', 'ENCRYPTION');
      try { loadSdk(); } catch { throw new Failure('SDK'); }
    } else if (request.room) {
      ensure(request.allowPlain, 'CONSENT');
    }
    return {code: !request.room ? 'IDENTIFIED' : encryption ? 'ENCRYPTED' : 'PLAIN',
      accessToken: created};
  } catch (error) {
    if (created) {
      // Retire only the new device, never an imported token or the previous working session.
      const api = client({profile: {homeserver: request.homeserver, accessToken: created}},
        transport, true);
      await api('logout', 'POST', {}).catch(() => {});
    }
    return {code: error instanceof Failure ? error.code : 'REJECTED'};
  } finally {
    request.password = '';
  }
}

if (require.main === module) {
  process.umask(0o077);
  connect(JSON.parse(fs.readFileSync(0, 'utf8'))).then(reply => process.stdout.write(JSON.stringify(reply)));
}
module.exports = {connect};
