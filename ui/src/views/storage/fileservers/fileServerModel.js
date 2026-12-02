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

// Pure helpers for the File Servers pages (Managed File Shares, DESIGN 4-9). No imports from the app, so the unit tests load them alone.

export const STATUS = { RUNNING: 'Running', DEGRADED: 'Degraded', DOWN: 'Down', UNKNOWN: 'Unknown' }

const DOWN_STATES = ['Stopped', 'Destroyed', 'Expunging', 'Error']
const DIRECTORY_BAD = ['degraded', 'unreachable', 'failed']

// The four-value Status column (DESIGN 9.3): the shared filesystem state and the poller's health, folded into one word.
export function friendlyStatus (record) {
  if (!record) return STATUS.UNKNOWN
  if (DOWN_STATES.includes(record.state)) return STATUS.DOWN
  if (record.state !== 'Ready') return STATUS.UNKNOWN
  switch (record.health) {
    case 'down': return STATUS.DOWN
    case 'degraded': return STATUS.DEGRADED
    case 'ok': return DIRECTORY_BAD.includes(record.directorystate) ? STATUS.DEGRADED : STATUS.RUNNING
    default: return STATUS.UNKNOWN
  }
}

export const DIRECTORY_LABELS = {
  not_joined: 'label.fileserver.directory.not.joined',
  joining: 'label.fileserver.directory.joining',
  joined: 'label.fileserver.directory.joined',
  degraded: 'label.fileserver.directory.degraded',
  unreachable: 'label.fileserver.directory.unreachable',
  failed: 'label.fileserver.directory.failed'
}

export function directoryBadge (state) {
  switch (state) {
    case 'joined': return 'success'
    case 'joining': return 'processing'
    case 'degraded': return 'warning'
    case 'unreachable':
    case 'failed': return 'error'
    default: return 'default'
  }
}

export function csvList (value) {
  if (!value) return []
  return String(value).split(',').map(s => s.trim()).filter(s => s.length > 0)
}

export function formatBytes (value) {
  if (value === undefined || value === null || value === '' || isNaN(Number(value))) return ''
  let n = Number(value)
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB']
  let i = 0
  while (n >= 1024 && i < units.length - 1) {
    n /= 1024
    i++
  }
  return (i === 0 ? String(n) : n.toFixed(n >= 100 ? 0 : 1)) + ' ' + units[i]
}

// The name clients use: the FQDN once joined (Kerberos needs it), else the NetBIOS name. Never an IP: SMB over QUIC and Kerberos refuse addresses.
export function serverHost (server) {
  if (!server) return ''
  return server.fqdn || server.hostname || ''
}

export function uncPath (server, shareName) {
  const host = serverHost(server)
  if (!host) return ''
  return '\\\\' + host + (shareName ? '\\' + shareName : '')
}

export function connectionSteps (server, shareName) {
  const host = serverHost(server)
  if (!host) return []
  const share = shareName || '<share>'
  return [
    { os: 'Windows', command: 'net use Z: ' + uncPath(server, share) + ' /persistent:yes', note: 'label.fileserver.connect.windows.note' },
    { os: 'macOS', command: 'smb://' + host + '/' + share, note: 'label.fileserver.connect.mac.note' },
    { os: 'Linux', command: 'sudo mount -t cifs //' + host + '/' + share + ' /mnt/' + share + ' -o sec=krb5,vers=3.1.1,multiuser', note: 'label.fileserver.connect.linux.note' }
  ]
}

// Validation (messages are i18n keys)
export const NETBIOS_RE = /^[A-Za-z0-9][A-Za-z0-9-]{0,14}$/
export const SHARE_NAME_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/
export const IPV4_RE = /^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$/
const RESERVED_SHARES = ['global', 'homes', 'printers', 'ipc', 'admin', 'c', 'con', 'prn', 'aux', 'nul']

export function validNetbios (name) {
  return NETBIOS_RE.test(name || '') && !/-$/.test(name)
}

export function validShareName (name) {
  if (!SHARE_NAME_RE.test(name || '') || /\.$/.test(name)) return false
  const base = name.toLowerCase().split('.')[0]
  return !RESERVED_SHARES.includes(base) && !/^(com|lpt)[1-9]$/.test(base)
}

export function validDnsServers (value) {
  const list = csvList(value)
  return list.length >= 1 && list.length <= 4 && list.every(ip => IPV4_RE.test(ip))
}

export function validCidrs (value) {
  return csvList(value).every(c => {
    const [ip, bits] = c.split('/')
    return IPV4_RE.test(ip) && bits !== undefined && /^\d{1,2}$/.test(bits) && Number(bits) <= 32
  })
}

export function validRealm (realm) {
  return /^([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z]{2,}$/.test(realm || '')
}

// Placement pre-check (DESIGN 7.1). v1 gateways run on Proxmox (External) clusters selected by the File Server offering's host tag.
// network: a listNetworks entry. hosts: listHosts type=Routing entries of the zone, or null when the caller may not list hosts.
// Returns { ok, reason, partial } where reason is an i18n key.
export function placementCheck (network, offering, hosts, l2) {
  if (!network) return { ok: false, reason: 'message.fileserver.precheck.nonetwork' }
  const supported = network.type === 'L2' || network.type === 'Isolated'
  if (!supported) return { ok: false, reason: 'message.fileserver.precheck.network.type' }
  if (network.type === 'L2' && !(l2 && l2.ipaddress && l2.netmask && l2.gateway)) {
    return { ok: false, reason: 'message.fileserver.precheck.l2.address' }
  }
  if (hosts === null || hosts === undefined) return { ok: true, partial: true }
  const external = hosts.filter(h => h.hypervisor === 'External' && h.state === 'Up' && h.resourcestate === 'Enabled')
  if (external.length === 0) return { ok: false, reason: 'message.fileserver.precheck.nohost' }
  const tags = csvList(offering && offering.hosttags)
  if (tags.length > 0 && !external.some(h => csvList(h.hosttags).some(t => tags.includes(t)))) {
    return { ok: false, reason: 'message.fileserver.precheck.notag' }
  }
  return { ok: true, partial: false }
}

export const SNAPSHOT_DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN']
