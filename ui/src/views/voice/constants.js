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

// Destination types follow OTW's "Add a Destination" dialog (D19). `kind` is the carrier-neutral spi.Destination.Type name.
export const DEST_TYPES = [
  { value: 'sip_trunk', kind: 'TRUNK', label: 'SIP' },
  { value: 'fax_to_email', kind: 'FAX', label: 'Fax2Email (Additional Monthly Fee Applies)' },
  { value: 'pstn', kind: 'PSTN', label: 'Redirect (Calls Charged)' },
  { value: 'hangup', kind: 'HANGUP', label: 'Hangup' },
  { value: 'voicemail', kind: 'VOICEMAIL', label: 'Voicemail' },
  { value: 'dialplan', kind: 'DIALPLAN', label: 'Dialplan' },
  { value: 'callflow', kind: 'CALLFLOW', label: 'Call Flow' }
]
export const DEST_PREFIX = { sip_trunk: 'SIP/', fax_to_email: 'FAX2EMAIL/', pstn: 'PSTN/', hangup: 'HANGUP/', voicemail: 'VOICEMAIL/', dialplan: 'DIALPLAN/', callflow: 'CONDROUTE/' }

// Only E164 (inbound CID and destination format) and `pid` (P-Asserted-ID) are known portal values (otw_voice.py route_did defaults).
// The other options are shown as the portal's page lists them; the numbers lane must confirm their posted values against OTW before it enables them.
export const CID_FORMATS = [{ value: 'E164', label: 'E164 (e.g. 6186170508#)' }]
export const CID_HEADERS = [{ value: 'pid', label: 'P-Asserted-ID' }]
export const FAILOVER_OPTIONS = [{ value: -1, label: 'Fail over if unreachable' }, ...[3, 5, 10, 15, 20, 30, 45, 60, 120, 180].map(n => ({ value: n, label: 'Fail over after ' + n + ' seconds' }))]
export const Q850 = [
  [1, 'Unallocated number'], [16, 'Normal clearing'], [17, 'User busy'], [18, 'No user responding'], [19, 'No answer from user'],
  [21, 'Call rejected'], [27, 'Destination out of order'], [28, 'Invalid number format'], [34, 'No circuit available'],
  [38, 'Network out of order'], [41, 'Temporary failure'], [42, 'Congestion'], [47, 'Resource unavailable'], [102, 'Recovery on timer expiry']
].map(([v, l]) => ({ value: String(v), label: v + ' — ' + l }))
export const SIP_DOMAIN = 'sip.netsip.net.au'

// Country whitelist for PSTN redirects (D16): E.164 prefix -> ISO code. The server holds the authoritative table; this one only labels the choices.
export const COUNTRIES = [
  { code: 'AU', name: 'Australia', prefix: '61' }, { code: 'NZ', name: 'New Zealand', prefix: '64' }, { code: 'GB', name: 'United Kingdom', prefix: '44' },
  { code: 'US', name: 'United States / Canada', prefix: '1' }, { code: 'SG', name: 'Singapore', prefix: '65' }, { code: 'IN', name: 'India', prefix: '91' },
  { code: 'PH', name: 'Philippines', prefix: '63' }, { code: 'ID', name: 'Indonesia', prefix: '62' }, { code: 'JP', name: 'Japan', prefix: '81' },
  { code: 'HK', name: 'Hong Kong', prefix: '852' }, { code: 'MY', name: 'Malaysia', prefix: '60' }, { code: 'ZA', name: 'South Africa', prefix: '27' }
]
export function countryOf (number) {
  const n = String(number || '').replace(/\D/g, '')
  return COUNTRIES.slice().sort((a, b) => b.prefix.length - a.prefix.length).find(c => n.startsWith(c.prefix)) || null
}

export const SELF_SERVICE_DESTINATIONS = ['trunk', 'dialplan', 'callflow', 'voicemail', 'fax', 'hangup', 'pstn']

export function routeDefaults () {
  return { inboundCid: 'E164', destFormat: 'E164', cof: [], ruri: '', failover: -1, cidHeader: 'pid', progressTimeout: 3, transport: 'UDP' }
}
