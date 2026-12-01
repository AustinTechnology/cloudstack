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

// Emergency (IPND) locations (DESIGN 21): the pure helpers of the Emergency Locations page, kept here so they can be unit-tested.

export const LOCID = /^LOC\d{12}$/

// The flags shown on a location row, in display order: { key, label, color, title }.
export function flagsOf (r) {
  const out = []
  if (r.missingfields) out.push({ key: 'missing', label: 'missing fields', color: 'red', title: 'Missing IPND fields: ' + r.missingfields })
  if (r.uploaderrors) out.push({ key: 'upload', label: 'upload errors', color: 'red', title: r.uploaderrors })
  if (r.shared) out.push({ key: 'shared', label: 'shared', color: 'orange', title: 'Numbers of several domains use this location: split it per customer' })
  if (r.duplicate) out.push({ key: 'duplicate', label: 'duplicate', color: 'orange', title: 'Another location has the same LocID or address' })
  if (r.stale) out.push({ key: 'stale', label: 'stale', color: 'gold', title: 'Not updated at the carrier for 6 months: reconcile it' })
  if (r.unused) out.push({ key: 'unused', label: 'unused', color: 'default', title: 'No number uses this location' })
  return out
}

// Geographic numbers need an emergency address; 13/1300/1800 numbers are inbound only.
export function withoutLocation (numbers) {
  return (numbers || []).filter(n => !n.ipndlocationid && !['13', '1300', '1800'].includes(n.kind))
}

function title (s) {
  return String(s || '').toLowerCase().replace(/\b\w/g, c => c.toUpperCase())
}

// The OTW naming pattern "Customer, LOCALITY, STATE" (names must be unique at OTW).
export function defaultName (tenant, candidate) {
  const p = partsOf(candidate)
  const where = [p.locality_name, p.state_territory_code].filter(Boolean).join(', ')
  return [tenant ? title(tenant) : '', where].filter(Boolean).join(', ')
}

export function partsOf (candidate) {
  if (!candidate || !candidate.parts) return {}
  if (typeof candidate.parts === 'object') return candidate.parts
  try {
    return JSON.parse(candidate.parts) || {}
  } catch (e) {
    return {}
  }
}

// createVoiceEmergencyLocation / replaceVoiceEmergencyLocation parameters for the wizard's values. A picked candidate sends its LocID, parts and
// formatted address (Voice turns them into the OTW fields); the manual path sends the typed LocID and free-text address.
export function requestOf (v) {
  const p = { name: (v.name || '').trim(), contactname: (v.contactname || '').trim(), contactphone: (v.contactphone || '').trim() }
  if (v.contactname2) p.contactname2 = v.contactname2.trim()
  if (v.manual) {
    if (v.locid) p.locid = v.locid.trim().toUpperCase()
    p.locsource = 'manual'
    p.address = (v.address || '').trim()
  } else if (v.candidate) {
    if (v.candidate.locid) p.locid = v.candidate.locid
    p.locsource = v.candidate.source === 'siteconnection' ? 'siteconnection' : 'carbon'
    p.parts = typeof v.candidate.parts === 'string' ? v.candidate.parts : JSON.stringify(v.candidate.parts || {})
    p.formatted = v.candidate.formatted
  }
  if (v.otwaddress) p.otwaddress = v.otwaddress
  return p
}

// The candidates of a search answer and its status row (state manual/busy with a message and, when busy, the wait).
export function splitSearch (rows) {
  const candidates = (rows || []).filter(r => r.locid)
  const status = (rows || []).find(r => !r.locid) || null
  return { candidates, status }
}

export function matchCandidates (r) {
  try {
    const l = JSON.parse(r.matchcandidates || '[]')
    return Array.isArray(l) ? l : []
  } catch (e) {
    return []
  }
}
