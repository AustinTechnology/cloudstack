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

// Helpers for the deskphone forms (D20): the choices come from the chosen PBX (listVoicePhoneOptions), so these only shape them.

// CloudStack provisions through the PBX's RPS only (the PBX registers the MAC itself): the other methods the PBX lists are shown but not selectable.
export const USABLE_METHODS = ['rps', 'rps_fqdn']

// "805ec01122" -> "80:5E:C0:11:22": hex digits only, upper case, at most 12, a colon between pairs (none trailing, so backspace works)
export function formatMac (text) {
  const hex = String(text || '').replace(/[^0-9a-fA-F]/g, '').toUpperCase().slice(0, 12)
  return hex.replace(/(..)(?=.)/g, '$1:')
}

export function macComplete (text) {
  return /^([0-9A-F]{2}:){5}[0-9A-F]{2}$/.test(String(text || ''))
}

const TYPE_LABELS = { Deskphone: 'Deskphones', Conferencephone: 'Conference phones', Conference: 'Conference phones', DECT: 'DECT' }

// Models grouped by the type the PBX gives (Deskphone, Conferencephone, DECT); a flat list when it gives none.
export function modelOptions (models) {
  const groups = {}
  const order = []
  ;(models || []).forEach(m => {
    const key = m.type || ''
    if (!groups[key]) { groups[key] = []; order.push(key) }
    groups[key].push({ value: m.model, label: m.model })
  })
  if (order.length === 1 && order[0] === '') return groups['']
  return order.map(k => ({ label: TYPE_LABELS[k] || k || 'Other', options: groups[k] }))
}

export function extensionLabel (e) {
  const n = Number(e.phones) || 0
  return e.number + (e.name ? ' — ' + e.name : '') + (n ? ' · ' + n + (n === 1 ? ' phone' : ' phones') : '')
}

export function extensionOptions (extensions) {
  return (extensions || []).map(e => ({ value: e.number, label: extensionLabel(e) }))
}

// An extension that has phones other than the one being changed: allowed (a PBX takes several per extension), but the form warns.
export function extensionWarning (extensions, number, ownPhonesOnIt) {
  const e = (extensions || []).find(x => x.number === number)
  if (!e) return null
  const others = (Number(e.phones) || 0) - (ownPhonesOnIt || 0)
  if (others <= 0) return null
  return 'Extension ' + e.number + ' already has ' + others + (others === 1 ? ' phone' : ' phones') + (e.phonemodels ? ' (' + e.phonemodels + ')' : '') +
    '. The PBX allows several phones on one extension; calls ring on all of them.'
}

// Default: rps when the PBX offers it for the model, else rps_fqdn, else nothing to select.
export function defaultMethod (methods) {
  const m = methods || []
  return USABLE_METHODS.find(x => m.includes(x)) || ''
}

export function methodOptions (methods) {
  return (methods || []).map(m => (USABLE_METHODS.includes(m) ? { value: m, label: m } : { value: m, label: m + ' (not used by CloudStack)', disabled: true }))
}

// Default template: the first built-in (YSDP_) one, else the first.
export function defaultTemplate (templates) {
  const t = templates || []
  const ysdp = t.find(x => (x.name || '').startsWith('YSDP_'))
  return ysdp ? ysdp.name : (t.length ? t[0].name : '')
}
