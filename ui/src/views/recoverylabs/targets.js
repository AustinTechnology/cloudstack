// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
// Helpers of the Recovery Labs Targets page (DESIGN 3.2, 12.2): reading the check lines of testRecoveryLabTarget, and turning the form into API parameters.
// Kept out of Targets.vue so they are unit-tested without mounting the page.

export const LEVELS = {
  OK: { color: 'green', icon: 'check-circle-outlined' },
  WARN: { color: 'orange', icon: 'warning-outlined' },
  FAIL: { color: 'red', icon: 'close-circle-outlined' },
  INFO: { color: 'blue', icon: 'info-circle-outlined' }
}

// testRecoveryLabTarget stores one line per check, each starting OK:, WARN: or FAIL:
export function parseChecks (detail) {
  if (!detail) {
    return []
  }
  return String(detail).split('\n').map(l => l.trim()).filter(l => l).map(l => {
    const m = /^(OK|WARN|FAIL):\s*(.*)$/.exec(l)
    return m ? { level: m[1], text: m[2] } : { level: 'INFO', text: l }
  })
}

export function countChecks (checks) {
  const n = { ok: 0, warn: 0, fail: 0 }
  checks.forEach(c => {
    if (c.level === 'OK') {
      n.ok++
    } else if (c.level === 'WARN') {
      n.warn++
    } else if (c.level === 'FAIL') {
      n.fail++
    }
  })
  return n
}

export function readinessColor (readiness) {
  return readiness === 'Ready' ? 'green' : readiness === 'Not ready' ? 'red' : 'default'
}

export const DEFAULT_FORM = {
  name: '',
  kind: 'proxmox',
  clusterid: undefined,
  pveapi: '',
  tokenid: '',
  tokensecret: '',
  validatessl: false,
  pool: 'recoverylabs',
  vmidmin: 990000,
  vmidmax: 990999,
  tag: 'recoverylabs',
  bridge: 'vmbr0',
  stagingstorage: 'veeam-restore',
  restorestorage: '',
  verifiertemplate: '',
  workerid: undefined,
  maxconcurrentruns: 2
}

// The edit form starts from the row; the secret is write-only, so it starts empty and an empty secret means "keep the stored one"
export function formFor (record) {
  if (!record) {
    return { ...DEFAULT_FORM }
  }
  return {
    ...DEFAULT_FORM,
    name: record.name,
    kind: record.kind,
    clusterid: record.clusterid,
    pveapi: record.pveapi || '',
    tokenid: record.tokenid || '',
    tokensecret: '',
    validatessl: record.validatessl === true,
    pool: record.pool,
    vmidmin: record.vmidmin,
    vmidmax: record.vmidmax,
    tag: record.tag,
    bridge: record.bridge,
    stagingstorage: record.stagingstorage || '',
    restorestorage: record.restorestorage || '',
    verifiertemplate: record.verifiertemplate || '',
    workerid: record.workerid || undefined,
    maxconcurrentruns: record.maxconcurrentruns
  }
}

// Parameters of addRecoveryLabTarget / updateRecoveryLabTarget. An empty field is left out, except that on edit an emptied storage or template is sent as a blank so it can be cleared.
export function paramsFor (form, id) {
  const p = {}
  const editing = !!id
  if (editing) {
    p.id = id
  }
  const text = ['name', 'pveapi', 'tokenid', 'pool', 'tag', 'bridge']
  text.forEach(k => {
    if (form[k] !== undefined && String(form[k]).trim() !== '') {
      p[k] = String(form[k]).trim()
    }
  })
  ;['stagingstorage', 'restorestorage', 'verifiertemplate', 'workerid'].forEach(k => {
    const v = form[k] === undefined || form[k] === null ? '' : String(form[k]).trim()
    if (v !== '' || editing) {
      p[k] = v
    }
  })
  if (!editing && form.kind) {
    p.kind = form.kind
  }
  if (form.clusterid) {
    p.clusterid = form.clusterid
  }
  if (form.tokensecret) {
    p.tokensecret = form.tokensecret
  }
  p.validatessl = form.validatessl === true
  ;['vmidmin', 'vmidmax', 'maxconcurrentruns'].forEach(k => {
    if (form[k] !== undefined && form[k] !== null && form[k] !== '') {
      p[k] = form[k]
    }
  })
  return p
}

// {"<command>response": {"recoverylabtarget": ...}}
export function rootOf (json, cmd) {
  return (json && json[cmd.toLowerCase() + 'response']) || {}
}
