'use strict'
// uos-supervisor: stands in for UniFi OS Server's host supervisor (uosserver-service) inside a Kubernetes pod.
// Connects to unifi-core's supervisor WebSocket on the shared pod loopback and answers UCP4 requests.
const fs = require('fs')
const path = require('path')
const crypto = require('crypto')
const WebSocket = require('ws')
const UCP = require('@ubnt/ucp4')

const CORE = process.env.CORE_URL || 'http://127.0.0.1:11081'
const WS_URL = process.env.SUPERVISOR_WS || 'wss://127.0.0.1:11084/api/ws/supervisor'
const CORE_CERT = process.env.CORE_CERT || '/data/unifi-core/config/unifi-core.crt'
const STATE_DIR = process.env.STATE_DIR || '/data/uos-supervisor'
// UniFi OS only accepts 1024-65535 here; the platform proxy publishes it on 443 and 11443.
const WEB_PORT = (p => (p >= 1024 && p <= 65535 ? p : 11443))(parseInt(process.env.PUBLIC_WEB_PORT || '11443', 10))
const log = (...a) => console.log(new Date().toISOString(), ...a)
const short = v => { try { const s = typeof v === 'string' ? v : JSON.stringify(v); return s && s.length > 400 ? s.slice(0, 400) + '…' : s } catch (_) { return String(v) } }
const redact = v => JSON.parse(JSON.stringify(v ?? null, (k, x) => /token|secret|password|key/i.test(k) && typeof x === 'string' ? `<redacted:${x.length}>` : x))

fs.mkdirSync(STATE_DIR, { recursive: true })
const writeState = (name, obj) => fs.writeFileSync(path.join(STATE_DIR, name), JSON.stringify(obj, null, 2))

function cgroupMemMb () {
  for (const f of ['/sys/fs/cgroup/memory.max']) {
    try { const v = fs.readFileSync(f, 'utf8').trim(); if (v !== 'max') return Math.floor(parseInt(v, 10) / 1048576) } catch (_) {}
  }
  return Math.floor(require('os').totalmem() / 1048576)
}
function resources () {
  // Report the UniFi OS container's allocation (Downward API), not this sidecar's own cgroup.
  const cpus = parseInt(process.env.UOS_CPUS || '0', 10) || require('os').cpus().length
  const ram = parseInt(process.env.UOS_RAM_MB || '0', 10) || cgroupMemMb()
  let storageGb = 0
  try { const s = fs.statfsSync('/data'); storageGb = Math.floor(s.blocks * s.bsize / 1024 ** 3) } catch (_) {}
  return { cpus: { min: cpus, max: cpus, current: cpus }, ramMb: { min: ram, max: ram, current: ram }, storageGb: { min: storageGb, max: storageGb, current: storageGb } }
}

const handlers = {
  firmwareUpdateToken: async () => { writeState('firmware-token.present', { at: new Date().toISOString() }); return {} },
  firmwareReleaseChannel: async body => { writeState('release-channel.json', body); return {} },
  getPorts: async () => ({ webPort: WEB_PORT }),
  setPorts: async () => { throw Object.assign(new Error('Ports are managed by the platform'), { code: 1 }) },
  getResources: async () => resources(),
  setResources: async () => { throw Object.assign(new Error('Resources are managed by the platform'), { code: 1 }) },
  hasLegacyNet: async () => ({ hasLegacyNet: false }),
  legacyNetBackup: async () => ({ backupCreated: false, error: 'No legacy Network installation' }),
  exportSupportData: async body => { log('exportSupportData requested', short(body)); return {} },
  firmwareUpdate: async body => {
    const file = typeof body === 'string' ? body : (body && (body.path || body.file)) || null
    const req = { requestedAt: new Date().toISOString(), body: redact(body), file, exists: false }
    if (file && fs.existsSync(file)) {
      req.exists = true
      req.size = fs.statSync(file).size
      req.sha256 = await new Promise((resolve, reject) => {
        const h = crypto.createHash('sha256')
        fs.createReadStream(file).on('data', d => h.update(d)).on('end', () => resolve(h.digest('hex'))).on('error', reject)
      })
    }
    writeState('pending-update.json', req)
    log('firmwareUpdate requested ->', short(req))
    if (!req.sha256) throw Object.assign(new Error('Update file not found'), { code: 1 })
    // Hand the request to the platform: annotate our own StatefulSet; uos-updater does the rest.
    await patchOwnStatefulSet({ metadata: { annotations: {
      'uos.austincloud.com.au/update-sha256': req.sha256,
      'uos.austincloud.com.au/update-requested-at': req.requestedAt
    } } })
    log('update request handed to platform updater')
    return {}
  }
}

async function patchOwnStatefulSet (patch) {
  const sa = '/var/run/secrets/kubernetes.io/serviceaccount'
  const ns = fs.readFileSync(`${sa}/namespace`, 'utf8').trim()
  const name = process.env.STS_NAME
  if (!name) throw new Error('STS_NAME not set')
  const https = require('https')
  const body = JSON.stringify(patch)
  await new Promise((resolve, reject) => {
    const r = https.request({
      host: process.env.KUBERNETES_SERVICE_HOST, port: process.env.KUBERNETES_SERVICE_PORT, method: 'PATCH',
      path: `/apis/apps/v1/namespaces/${ns}/statefulsets/${name}`,
      ca: fs.readFileSync(`${sa}/ca.crt`),
      headers: { Authorization: `Bearer ${fs.readFileSync(`${sa}/token`, 'utf8').trim()}`, 'Content-Type': 'application/merge-patch+json', 'Content-Length': Buffer.byteLength(body) }
    }, res => { res.resume(); res.statusCode < 300 ? resolve() : reject(new Error(`k8s PATCH ${res.statusCode}`)) })
    r.on('error', reject); r.end(body)
  })
}

// ---- console-state (DESIGN 5.2): tell the platform what the console reports, via our own StatefulSet annotation ----
// The plugin reads this from the StatefulSet list. Writes are debounced (>= 10 s apart), made only on change, and
// repeated as a heartbeat every 10 minutes. The annotation holds no secret: only flags, versions and a timestamp.
const CONSOLE_STATE = 'uos.austincloud.com.au/console-state'
const DEBOUNCE_MS = parseInt(process.env.STATE_DEBOUNCE_MS || '10000', 10)
const HEARTBEAT_MS = 600000
const POLL_MS = parseInt(process.env.STATE_POLL_MS || '60000', 10)
const consoleState = { connected: false, isSetup: false, version: null, networkVersion: null, deviceState: null }
let lastEventAt = 0
let lastWritten = null
let lastWriteAt = 0
let writeTimer = null
let writing = false

const pick = (o, paths) => {
  for (const p of paths) {
    let v = o
    for (const k of p.split('.')) { v = v && typeof v === 'object' ? v[k] : undefined }
    if (v !== undefined && v !== null && v !== '') return v
  }
  return null
}
const asText = v => (v === null || v === undefined ? null : String(v))

// Fold a systemState body (or a /api/system reply) into consoleState. The exact field set is a [Lab] item (DESIGN 10.4 #8),
// so every field has several candidate paths and a field that is absent keeps its last value.
function absorbSystemState (body) {
  if (!body || typeof body !== 'object') return false
  const setup = pick(body, ['isSetup', 'system.isSetup', 'state.isSetup'])
  if (typeof setup === 'boolean') consoleState.isSetup = setup
  const version = pick(body, ['version', 'osVersion', 'uosVersion', 'system.version', 'unifiOs.version', 'unifiCore.version'])
  if (version) consoleState.version = asText(version)
  const net = pick(body, ['networkVersion', 'network.version', 'applications.network.version', 'apps.network.version', 'controllers.network.version'])
  if (net) consoleState.networkVersion = asText(net)
  const dev = pick(body, ['deviceState', 'state', 'status'])
  if (typeof dev === 'string') consoleState.deviceState = dev
  return setup !== null || version !== null
}

function stateJson (now) {
  return JSON.stringify({ ...consoleState, at: new Date(now).toISOString() })
}

async function flushConsoleState () {
  writeTimer = null
  if (writing) return scheduleConsoleState()
  const now = Date.now()
  const comparable = JSON.stringify(consoleState)
  const changed = comparable !== lastWritten
  if (!changed && now - lastWriteAt < HEARTBEAT_MS) return
  writing = true
  try {
    await patchOwnStatefulSet({ metadata: { annotations: { [CONSOLE_STATE]: stateJson(now) } } })
    lastWritten = comparable
    lastWriteAt = now
  } catch (e) {
    log('console-state write failed:', e.message)
    lastWriteAt = now - DEBOUNCE_MS + 2000 // retry soon, but not in a tight loop
  } finally { writing = false }
}

// Schedule a write no sooner than DEBOUNCE_MS after the previous one.
function scheduleConsoleState () {
  if (writeTimer) return
  const wait = Math.max(0, lastWriteAt + DEBOUNCE_MS - Date.now())
  writeTimer = setTimeout(flushConsoleState, wait)
}

// Fallback for a console whose systemState events lack the fields: poll loopback /api/system.
async function pollSystem () {
  if (Date.now() - lastEventAt < 2 * POLL_MS) return
  try {
    const r = await fetch(`${CORE}/api/system`)
    if (r.ok) {
      const body = await r.json()
      // A real console reports isSetup:false in /api/system only while unclaimed and omits the field afterwards (cks-test-137, DESIGN 10.4 item 8).
      if (body && typeof body === 'object' && typeof body.isSetup !== 'boolean' && !(body.system && typeof body.system.isSetup === 'boolean')) body.isSetup = true
      if (absorbSystemState(body)) scheduleConsoleState()
    }
  } catch (_) { /* core not up yet */ }
}
setInterval(pollSystem, POLL_MS).unref()
setInterval(() => { scheduleConsoleState() }, HEARTBEAT_MS).unref()

async function getToken () {
  const r = await fetch(`${CORE}/api/supervisor/token`)
  if (!r.ok) throw new Error(`token endpoint ${r.status}`)
  const t = (await r.text()).trim().replace(/^"|"$/g, '')
  if (!t) throw new Error('empty token')
  return t
}

let backoff = 2000
async function connect () {
  let token
  try { token = await getToken() } catch (e) { log('core not ready:', e.message); return setTimeout(connect, backoff) }
  const opts = { headers: { Authorization: `Bearer ${token}` } }
  let pinned = null
  if (WS_URL.startsWith('wss:')) {
    // Same as the host supervisor: pin the console's own self-signed certificate.
    try { pinned = new crypto.X509Certificate(fs.readFileSync(CORE_CERT)).fingerprint256 } catch (e) { log('core cert not ready:', e.message); return setTimeout(connect, backoff) }
    opts.rejectUnauthorized = false
  }
  const ws = new WebSocket(WS_URL, opts)
  if (pinned) {
    ws.on('upgrade', res => {
      const fp = res.socket.getPeerX509Certificate && res.socket.getPeerX509Certificate()?.fingerprint256
      if (fp !== pinned) { log('certificate pin mismatch, closing'); ws.terminate() }
    })
  }
  const ucp = new UCP(ws, { requestTimeout: 30000 })
  ws.on('unexpected-response', (_, res) => { log('ws rejected, HTTP', res.statusCode) })
  ucp.on('open', () => {
    backoff = 2000; log('connected to unifi-core supervisor endpoint'); writeState('status.json', { connected: true, since: new Date().toISOString() })
    consoleState.connected = true; scheduleConsoleState()
  })
  ucp.on('request', async req => {
    const h = handlers[req.action]
    log('request', req.action, /token|secret|password|key/i.test(req.action) ? '<redacted>' : short(redact(req.body)))
    if (!h) { log('  unhandled -> error'); return req.respond({}, `Unsupported action ${req.action}`, 1002) }
    try { const out = await h(req.body); log('  ->', short(out)); await req.respond(out) } catch (e) { log('  -> error', e.message); await req.respond({}, e.message, e.code || 1) }
  })
  ucp.on('event', ev => {
    log('event', ev.name, short(redact(ev.body)))
    // The console sends no systemState with isSetup:true after /api/setup; setupCompleted is the signal.
    if (ev.name === 'setupCompleted') { consoleState.isSetup = true; scheduleConsoleState() }
    // The Network application announces its version in runnableStateChanged (systemState and /api/system carry no version).
    if (ev.name === 'runnableStateChanged' && ev.body && ev.body.name === 'network' && ev.body.updates && typeof ev.body.updates.version === 'string' && ev.body.updates.version) {
      consoleState.networkVersion = ev.body.updates.version; scheduleConsoleState()
    }
    if (ev.name === 'systemState') {
      writeState('system-state.json', redact(ev.body))
      lastEventAt = Date.now()
      absorbSystemState(ev.body)
      scheduleConsoleState()
    }
  })
  for (const t of ['cmd', 'httpRequest', 'log']) ucp.on(t, m => log('unhandled', t, short(m.header)))
  ucp.on('error', e => log('ucp error', e.message))
  ucp.on('connectionerror', e => log('ws error', e.message))
  ucp.on('close', (code) => {
    log('disconnected', code); writeState('status.json', { connected: false, at: new Date().toISOString(), code })
    consoleState.connected = false; scheduleConsoleState()
    backoff = Math.min(backoff * 2, 30000); setTimeout(connect, backoff)
  })
}
process.on('SIGTERM', () => process.exit(0))
log('uos-supervisor starting; ws', WS_URL)
connect()
