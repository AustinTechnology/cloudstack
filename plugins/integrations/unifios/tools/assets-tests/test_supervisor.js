// Behaviour test for uos-supervisor.js console-state (DESIGN 5.2) with fake ws, UCP, https and Kubernetes files.
// Run: node tools/assets-tests/test_supervisor.js
'use strict'
const assert = require('assert')
const EventEmitter = require('events')
const fs = require('fs')
const os = require('os')
const path = require('path')
const Module = require('module')

process.env.STATE_DIR = fs.mkdtempSync(path.join(os.tmpdir(), 'uos-sup-'))
process.env.STS_NAME = 'uos'
process.env.SUPERVISOR_WS = 'ws://127.0.0.1:1/x'
process.env.STATE_DEBOUNCE_MS = '300'
process.env.STATE_POLL_MS = '3600000'
process.env.KUBERNETES_SERVICE_HOST = 'k8s.test'
process.env.KUBERNETES_SERVICE_PORT = '443'

const ucps = []
class FakeUCP extends EventEmitter { constructor () { super(); ucps.push(this) } }
class FakeWS extends EventEmitter { terminate () {} }
const realLoad = Module._load
Module._load = (req, ...rest) => (req === 'ws' ? FakeWS : req === '@ubnt/ucp4' ? FakeUCP : realLoad(req, ...rest))

const SA = '/var/run/secrets/kubernetes.io/serviceaccount'
const realRead = fs.readFileSync
fs.readFileSync = (f, ...a) => (String(f).startsWith(SA) ? ({ [`${SA}/namespace`]: 'uos-acme\n', [`${SA}/token`]: 'tok\n' }[f] || 'ca') : realRead(f, ...a))

const patches = []
const https = require('https')
https.request = (opts, cb) => {
  const chunks = []
  const req = new EventEmitter()
  req.end = body => {
    patches.push({ path: opts.path, method: opts.method, ctype: opts.headers['Content-Type'], body: JSON.parse(body) })
    cb({ statusCode: 200, resume () {} })
  }
  req.write = c => chunks.push(c)
  return req
}
global.fetch = async url => ({ ok: true, text: async () => '"core-token"', json: async () => ({}) })

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const states = () => patches.filter(p => p.body.metadata.annotations['uos.austincloud.com.au/console-state']).map(p => JSON.parse(p.body.metadata.annotations['uos.austincloud.com.au/console-state']))

;(async () => {
  require('../../src/main/resources/org/apache/cloudstack/unifios/assets/uos-supervisor.js')
  await sleep(100)
  assert.strictEqual(ucps.length, 1, 'connected to core')
  const ucp = ucps[0]

  ucp.emit('open')
  await sleep(100)
  assert.strictEqual(states().length, 1, 'write on connect')
  assert.strictEqual(states()[0].connected, true)
  assert.strictEqual(states()[0].isSetup, false)
  assert.strictEqual(patches[0].path, '/apis/apps/v1/namespaces/uos-acme/statefulsets/uos')
  assert.strictEqual(patches[0].ctype, 'application/merge-patch+json')

  // two quick systemState events are folded into one debounced write
  ucp.emit('event', { name: 'systemState', body: { isSetup: true, version: '5.1.42', applications: { network: { version: '10.2.1' } }, state: 'ready' } })
  ucp.emit('event', { name: 'systemState', body: { isSetup: true, version: '5.1.42', applications: { network: { version: '10.2.1' } }, state: 'ready' } })
  await sleep(100)
  assert.strictEqual(states().length, 1, 'debounced: not written again within the window')
  await sleep(400)
  assert.strictEqual(states().length, 2, 'one write after the window')
  const s = states()[1]
  assert.deepStrictEqual([s.connected, s.isSetup, s.version, s.networkVersion, s.deviceState], [true, true, '5.1.42', '10.2.1', 'ready'])
  assert.ok(!Number.isNaN(Date.parse(s.at)))

  // an event with the same content writes nothing more
  ucp.emit('event', { name: 'systemState', body: { isSetup: true, version: '5.1.42' } })
  await sleep(500)
  assert.strictEqual(states().length, 2, 'only on change')

  // secrets in an event body are redacted in the debug file; a disconnect clears connected
  ucp.emit('event', { name: 'systemState', body: { isSetup: true, version: '5.1.42', apiToken: 'sekrit' } })
  const saved = JSON.parse(realRead(path.join(process.env.STATE_DIR, 'system-state.json'), 'utf8'))
  assert.strictEqual(saved.apiToken, '<redacted:6>')
  ucp.emit('close', 1006)
  await sleep(500)
  assert.strictEqual(states().length, 3)
  assert.strictEqual(states()[2].connected, false)
  assert.ok(!JSON.stringify(patches).includes('sekrit'), 'no secret in any Kubernetes write')

  // a request whose action name is secret-shaped is logged as <redacted>
  const logs = []
  const ol = console.log; console.log = (...a) => { logs.push(a.join(' ')); ol(...a) }
  let replied
  ucp.emit('request', { action: 'firmwareUpdateToken', body: { token: 'sekrit' }, respond: async r => { replied = r } })
  await sleep(50)
  console.log = ol
  assert.ok(logs.some(l => l.includes('request firmwareUpdateToken <redacted>')))
  assert.ok(!logs.join('\n').includes('sekrit'))
  assert.deepStrictEqual(replied, {})
  console.log('PASS supervisor console-state')
  process.exit(0)
})().catch(e => { console.error('FAIL', e); process.exit(1) })
