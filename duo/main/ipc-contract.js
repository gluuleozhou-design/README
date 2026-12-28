'use strict';
// The complete list of things the interface may ask for. Every argument is
// checked here, in the main process, before any handler runs.

const { SCHEMA } = require('../server-management/settings');
const { TYPES, ACCESS } = require('../server-management/profile-store');

const isId = (v) => typeof v === 'string' && /^[0-9a-f-]{36}$/.test(v);
const isText = (max) => (v) => typeof v === 'string' && v.length <= max;
const isPlain = (v) => v !== null && typeof v === 'object' && Object.getPrototypeOf(v) === Object.prototype;
const shape = (fields) => (v) => isPlain(v)
  && Object.keys(v).every((k) => Object.hasOwn(fields, k))
  && Object.entries(fields).every(([k, [ok, optional]]) => (v[k] === undefined ? Boolean(optional) : ok(v[k])));
const oneOf = (list) => (v) => list.includes(v);

const LINKS = {
  wireguard: 'https://www.wireguard.com/',
  protonConfigs: 'https://protonvpn.com/support/wireguard-configurations',
};
const GUIDES = { selfHosting: 'self-hosting.md', remote: 'remote-servers.md' };

/** channel → list of argument validators */
const INVOKE = {
  'app:state': [],
  'app:openLink': [oneOf(Object.keys(LINKS))],
  'app:guide': [oneOf(Object.keys(GUIDES))],
  'vpn:connect': [],
  'vpn:disconnect': [],
  'vpn:leakCheck': [],
  'profiles:pickFile': [],
  'profiles:importText': [isText(64 * 1024)],
  'profiles:save': [shape({ token: [isId], name: [isText(200)], type: [oneOf(TYPES)], location: [isText(200)], provider: [isText(200)], access: [oneOf(ACCESS)] })],
  'profiles:update': [isId, shape({ name: [isText(200), true], location: [isText(200), true] })],
  'profiles:remove': [isId],
  'profiles:setDefault': [isId],
  'profiles:select': [isId],
  'profiles:test': [isId],
  'settings:set': [(v) => isPlain(v) && Object.entries(v).every(([k, x]) => Object.hasOwn(SCHEMA, k) && SCHEMA[k][1](x))],
  'history:clear': [],
  'diagnostics:get': [],
  'diagnostics:copy': [],
  'diagnostics:save': [],
};

const PUSH = ['push:vpn', 'push:data'];

function validate(channel, args) {
  const rules = INVOKE[channel];
  return Boolean(rules) && args.length === rules.length && rules.every((ok, i) => ok(args[i]));
}

module.exports = { INVOKE, PUSH, LINKS, GUIDES, validate };
