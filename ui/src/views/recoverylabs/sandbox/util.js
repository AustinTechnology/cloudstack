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

// Helpers of the Recovery Labs Sandbox page (DESIGN 6): the lab VLAN pool and the stored verifier scripts. The server enforces every rule again;
// these only stop an obvious mistake before the call and keep the page's logic out of the component.

export const MIN_VLAN = 2
export const MAX_VLAN = 4094
export const MAX_PER_REQUEST = 256
export const SCRIPT_MAX_BYTES = 65536
export const SCRIPT_MAX_TIMEOUT = 300
export const SCRIPT_NAME = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/

const STATE_COLORS = { free: 'green', leased: 'blue', quarantined: 'red' }

export const stateColor = (state) => STATE_COLORS[state] || 'default'

// "1100-1107, 1110" -> { ids: [1100..1107, 1110], error: null }. The same grammar as the server's VlanRules.parse.
export function parseVlanSpec (spec) {
  const text = (spec || '').trim()
  if (!text) {
    return { ids: [], error: 'Give at least one VLAN id, for example 1100-1107' }
  }
  const ids = new Set()
  for (const raw of text.split(/[,;\s]+/)) {
    const part = raw.trim()
    if (!part) {
      continue
    }
    const m = /^(\d+)(?:\s*-\s*(\d+))?$/.exec(part)
    if (!m) {
      return { ids: [], error: `'${part}' is not a VLAN id or a range such as 1100-1107` }
    }
    const lo = parseInt(m[1], 10)
    const hi = m[2] === undefined ? lo : parseInt(m[2], 10)
    if (lo > hi) {
      return { ids: [], error: `The range ${part} is backwards` }
    }
    if (lo < MIN_VLAN || hi > MAX_VLAN) {
      return { ids: [], error: `VLAN ids run from ${MIN_VLAN} to ${MAX_VLAN}: ${part}` }
    }
    if (hi - lo + 1 > MAX_PER_REQUEST) {
      return { ids: [], error: `At most ${MAX_PER_REQUEST} VLANs per request` }
    }
    for (let v = lo; v <= hi; v++) {
      ids.add(v)
    }
    if (ids.size > MAX_PER_REQUEST) {
      return { ids: [], error: `At most ${MAX_PER_REQUEST} VLANs per request` }
    }
  }
  return { ids: [...ids].sort((a, b) => a - b), error: null }
}

// [1100, 1101, 1102, 1110] -> "1100-1102,1110"
export function specOf (ids) {
  const sorted = [...ids].sort((a, b) => a - b)
  const parts = []
  let i = 0
  while (i < sorted.length) {
    let j = i
    while (j + 1 < sorted.length && sorted[j + 1] === sorted[j] + 1) {
      j++
    }
    parts.push(j > i ? `${sorted[i]}-${sorted[j]}` : `${sorted[i]}`)
    i = j + 1
  }
  return parts.join(',')
}

export function poolSummary (rows) {
  const s = { total: 0, free: 0, leased: 0, quarantined: 0 }
  for (const r of rows || []) {
    s.total++
    if (s[r.state] !== undefined) {
      s[r.state]++
    }
  }
  return s
}

// Only a free VLAN can leave the pool; the server refuses the rest, so the page never offers it.
export const removable = (rows) => (rows || []).filter(r => r.state === 'free')

// When the VLAN changed hands: the lease for a leased one, the quarantine for a quarantined one.
export const sinceOf = (row) => row.state === 'quarantined' ? row.quarantined : (row.state === 'leased' ? row.leased : null)

export function byteLength (text) {
  let n = 0
  for (const ch of text || '') {
    const c = ch.codePointAt(0)
    n += c < 0x80 ? 1 : (c < 0x800 ? 2 : (c < 0x10000 ? 3 : 4))
  }
  return n
}

// null when the form can be sent, else what to fix. `isNew` also needs the name; an edit keeps it.
export function scriptProblem ({ name, body, timeoutsec, isNew }) {
  if (isNew && !SCRIPT_NAME.test((name || '').trim())) {
    return 'A script name is 1 to 64 letters, digits, dots, dashes or underscores, starting with a letter or digit'
  }
  if (!(body || '').trim()) {
    return 'The script body is empty'
  }
  if (byteLength(body) > SCRIPT_MAX_BYTES) {
    return 'The script body is larger than 64 KiB'
  }
  if (timeoutsec !== undefined && timeoutsec !== null && timeoutsec !== '') {
    const t = Number(timeoutsec)
    if (!Number.isInteger(t) || t < 1 || t > SCRIPT_MAX_TIMEOUT) {
      return `The timeout is 1 to ${SCRIPT_MAX_TIMEOUT} seconds`
    }
  }
  return null
}

// The arguments of createRecoveryLabScript / updateRecoveryLabScript from the form; a blank optional field is left out so an edit keeps it.
export function scriptRequest (form, isNew) {
  const r = { body: form.body }
  if (isNew) {
    r.name = form.name.trim()
  } else {
    r.id = form.id
  }
  if (form.description !== undefined && form.description !== null && (isNew ? form.description !== '' : true)) {
    r.description = form.description
  }
  if (form.interpreter) {
    r.interpreter = form.interpreter
  }
  if (form.timeoutsec !== undefined && form.timeoutsec !== null && form.timeoutsec !== '') {
    r.timeoutsec = form.timeoutsec
  }
  return r
}

// Where an error message is in an API failure.
export function errorText (e) {
  const d = e && e.response && e.response.data
  if (d) {
    const k = Object.keys(d)[0]
    if (k && d[k] && d[k].errortext) {
      return d[k].errortext
    }
  }
  return (e && (e.message || e.toString())) || 'The request failed'
}
