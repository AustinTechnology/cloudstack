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

import fs from 'fs'
import path from 'path'
import {
  friendlyStatus, uncPath, csvList, formatBytes, validNetbios, validShareName, validDnsServers, validCidrs, validRealm,
  placementCheck, connectionSteps, STATUS
} from '@/views/storage/fileservers/fileServerModel'

jest.mock('@/store', () => ({ getters: { apis: {}, userInfo: { roletype: 'Admin' }, listAllProjects: false } }))
jest.mock('@/api', () => ({ getAPI: jest.fn(() => Promise.resolve({})), postAPI: jest.fn(() => Promise.resolve({})) }))

describe('File server status', () => {
  it('folds state, health and directory into four values', () => {
    expect(friendlyStatus({ state: 'Ready', health: 'ok', directorystate: 'joined' })).toBe(STATUS.RUNNING)
    expect(friendlyStatus({ state: 'Ready', health: 'ok', directorystate: 'not_joined' })).toBe(STATUS.RUNNING)
    expect(friendlyStatus({ state: 'Ready', health: 'ok', directorystate: 'unreachable' })).toBe(STATUS.DEGRADED)
    expect(friendlyStatus({ state: 'Ready', health: 'degraded' })).toBe(STATUS.DEGRADED)
    expect(friendlyStatus({ state: 'Ready', health: 'down' })).toBe(STATUS.DOWN)
    expect(friendlyStatus({ state: 'Stopped', health: 'ok' })).toBe(STATUS.DOWN)
    expect(friendlyStatus({ state: 'Starting', health: 'ok' })).toBe(STATUS.UNKNOWN)
    expect(friendlyStatus({ state: 'Ready', health: 'unknown' })).toBe(STATUS.UNKNOWN)
    expect(friendlyStatus(null)).toBe(STATUS.UNKNOWN)
  })
})

describe('Names and connection text', () => {
  it('builds the UNC path from the FQDN once joined, else the NetBIOS name', () => {
    expect(uncPath({ hostname: 'FS01', fqdn: 'fs01.corp.example.com' }, 'Finance')).toBe('\\\\fs01.corp.example.com\\Finance')
    expect(uncPath({ hostname: 'FS01' })).toBe('\\\\FS01')
    expect(uncPath({})).toBe('')
  })

  it('never offers an IP address in the connection steps', () => {
    const steps = connectionSteps({ hostname: 'FS01', fqdn: 'fs01.corp.example.com', ipaddress: '10.1.2.3' }, 'Finance')
    expect(steps.map(s => s.os)).toEqual(['Windows', 'macOS', 'Linux'])
    steps.forEach(s => expect(s.command).not.toContain('10.1.2.3'))
    expect(steps[0].command).toContain('\\\\fs01.corp.example.com\\Finance')
    expect(connectionSteps({}, 'x')).toEqual([])
  })

  it('formats sizes and lists', () => {
    expect(formatBytes(0)).toBe('0 B')
    expect(formatBytes(1536)).toBe('1.5 KiB')
    expect(formatBytes(10 * 1073741824)).toBe('10.0 GiB')
    expect(formatBytes(null)).toBe('')
    expect(csvList(' a, b ,,c ')).toEqual(['a', 'b', 'c'])
  })
})

describe('Validation mirrors the server rules', () => {
  it('NetBIOS names', () => {
    expect(validNetbios('FS01')).toBe(true)
    expect(validNetbios('A-B')).toBe(true)
    expect(validNetbios('FS01-')).toBe(false)
    expect(validNetbios('A'.repeat(16))).toBe(false)
    expect(validNetbios('fs 01')).toBe(false)
  })

  it('share names', () => {
    expect(validShareName('Finance')).toBe(true)
    expect(validShareName('a.b-c_d')).toBe(true)
    expect(validShareName('Finance$')).toBe(false)
    expect(validShareName('My Share')).toBe(false)
    expect(validShareName('trailing.')).toBe(false)
    expect(validShareName('Global')).toBe(false)
    expect(validShareName('admin')).toBe(false)
    expect(validShareName('nul.txt')).toBe(false)
    expect(validShareName('com1')).toBe(false)
    expect(validShareName('')).toBe(false)
  })

  it('DNS servers, CIDRs and realm', () => {
    expect(validDnsServers('10.0.0.1, 10.0.0.2')).toBe(true)
    expect(validDnsServers('')).toBe(false)
    expect(validDnsServers('10.0.0.1,10.0.0.2,10.0.0.3,10.0.0.4,10.0.0.5')).toBe(false)
    expect(validDnsServers('dc01')).toBe(false)
    expect(validCidrs('')).toBe(true)
    expect(validCidrs('10.0.0.0/24, 192.168.1.0/28')).toBe(true)
    expect(validCidrs('10.0.0.0')).toBe(false)
    expect(validCidrs('10.0.0.0/33')).toBe(false)
    expect(validRealm('corp.example.com')).toBe(true)
    expect(validRealm('corp')).toBe(false)
  })
})

describe('Placement pre-check (DESIGN 7.1)', () => {
  const isolated = { type: 'Isolated' }
  const offering = { hosttags: 'CascadeLake' }
  const up = (tags) => ({ hypervisor: 'External', state: 'Up', resourcestate: 'Enabled', hosttags: tags })

  it('refuses a shared network and a missing network', () => {
    expect(placementCheck({ type: 'Shared' }, offering, null).ok).toBe(false)
    expect(placementCheck(undefined, offering, null).reason).toBe('message.fileserver.precheck.nonetwork')
  })

  it('needs the address of a layer 2 network', () => {
    expect(placementCheck({ type: 'L2' }, offering, null, {}).reason).toBe('message.fileserver.precheck.l2.address')
    expect(placementCheck({ type: 'L2' }, offering, null, { ipaddress: '10.0.0.5', netmask: '255.255.255.0', gateway: '10.0.0.1' }).ok).toBe(true)
  })

  it('is only partial when the caller cannot list hosts', () => {
    expect(placementCheck(isolated, offering, null)).toEqual({ ok: true, partial: true })
  })

  it('refuses when no Proxmox (External) host is up, or none carries the offering tag', () => {
    expect(placementCheck(isolated, offering, [{ hypervisor: 'KVM', state: 'Up', resourcestate: 'Enabled' }]).reason).toBe('message.fileserver.precheck.nohost')
    expect(placementCheck(isolated, offering, [{ ...up('Other'), state: 'Down' }]).reason).toBe('message.fileserver.precheck.nohost')
    expect(placementCheck(isolated, offering, [up('Other')]).reason).toBe('message.fileserver.precheck.notag')
    expect(placementCheck(isolated, offering, [up('Other, CascadeLake')])).toEqual({ ok: true, partial: false })
    expect(placementCheck(isolated, {}, [up('')])).toEqual({ ok: true, partial: false })
  })
})

describe('File Servers menu section', () => {
  const storage = require('@/config/section/storage').default
  const section = storage.children.find(c => c.name === 'fileserver')

  it('is gated by its list API and titled', () => {
    expect(section.permission).toEqual(['listFileServers'])
    expect(section.title).toBe('label.fileservers')
  })

  it('names an API on every action and hides destroy from plain users', () => {
    section.actions.forEach(a => expect(typeof a.api).toBe('string'))
    const destroy = section.actions.find(a => a.api === 'destroySharedFileSystem')
    expect(destroy.show({ state: 'Stopped' }, { userInfo: { roletype: 'User' } })).toBe(false)
    expect(destroy.show({ state: 'Stopped' }, { userInfo: { roletype: 'DomainAdmin' } })).toBe(true)
    expect(destroy.show({ state: 'Ready' }, { userInfo: { roletype: 'DomainAdmin' } })).toBe(false)
  })

  it('renders the four-value status column', () => {
    const col = section.columns().find(c => typeof c === 'object' && 'status' in c)
    expect(col.status({ state: 'Ready', health: 'ok' })).toBe('Running')
  })
})

describe('Translations', () => {
  const en = JSON.parse(fs.readFileSync(path.join(__dirname, '../../../../public/locales/en.json'), 'utf8'))
  const dir = path.join(__dirname, '../../../../src/views/storage/fileservers')
  const sources = fs.readdirSync(dir).map(f => fs.readFileSync(path.join(dir, f), 'utf8'))
  sources.push(fs.readFileSync(path.join(__dirname, '../../../../src/config/section/storage.js'), 'utf8'))

  it('has every fixed key the pages use', () => {
    const missing = new Set()
    sources.forEach(s => {
      for (const m of s.matchAll(/['"`]((?:label|message)\.[A-Za-z0-9_.]*fileserver[A-Za-z0-9_.]*[A-Za-z0-9_])['"`]/g)) {
        if (!(m[1] in en)) missing.add(m[1])
      }
    })
    expect([...missing]).toEqual([])
  })

  it('has the keys built from a suffix', () => {
    const suffixes = {
      'label.fileserver.directory.job.': ['join', 'leave'],
      'label.fileserver.share.': ['fullcontrol', 'change', 'read'],
      'label.fileserver.snapshot.schedule.': ['off', 'hourly', 'daily'],
      'label.fileserver.wizard.phase.': ['server', 'ready', 'join', 'share'],
      'message.fileserver.wizard.failed.': ['server', 'ready', 'join', 'share']
    }
    Object.keys(suffixes).forEach(prefix => suffixes[prefix].forEach(s => expect(en[prefix + s]).toBeDefined()))
  })
})
