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

import {
  byteLength, errorText, parseVlanSpec, poolSummary, removable, scriptProblem, scriptRequest, SCRIPT_MAX_BYTES, sinceOf, specOf, stateColor
} from '@/views/recoverylabs/sandbox/util'
import recoverylabs from '@/config/section/recoverylabs'
import Sandbox from '@/views/recoverylabs/Sandbox.vue'
import { getAPI, postAPI } from '@/api'
import fs from 'fs'
import path from 'path'

jest.mock('@/api', () => ({ getAPI: jest.fn(), postAPI: jest.fn() }))

// The page is imported (so its template is compiled by vue-jest) and its data, computed values and methods are driven on a plain object, as the other view specs do.
function page () {
  const ctx = { $t: (k, p) => k + (p ? JSON.stringify(p) : ''), $message: { error: jest.fn(), success: jest.fn() } }
  const vm = Object.assign(ctx, Sandbox.data.call(ctx), Sandbox.methods)
  Object.keys(Sandbox.computed).forEach(k => Object.defineProperty(vm, k, { get: () => Sandbox.computed[k].call(vm) }))
  return vm
}

const flush = () => new Promise(resolve => setTimeout(resolve))

describe('Recovery Labs Sandbox page', () => {
  beforeEach(() => {
    getAPI.mockReset()
    postAPI.mockReset()
  })

  it('is in the menu, gated on the VLAN list API, and its page file is where the section looks for it', () => {
    const e = recoverylabs.children.find(c => c.name === 'recoverylabsandbox')
    expect(e.permission).toEqual(['listRecoveryLabVlans'])
    expect(fs.existsSync(path.join(__dirname, '../../../src/views/recoverylabs/Sandbox.vue'))).toBe(true)
  })

  it('colours free, leased and quarantined VLANs differently', () => {
    expect(stateColor('free')).toBe('green')
    expect(stateColor('leased')).toBe('blue')
    expect(stateColor('quarantined')).toBe('red')
    expect(stateColor('other')).toBe('default')
  })

  it('reads VLAN lists and ranges like the server does', () => {
    expect(parseVlanSpec('1110, 1100-1102,1101')).toEqual({ ids: [1100, 1101, 1102, 1110], error: null })
    for (const bad of ['', '  ', 'abc', '1100-', '1107-1100', '0', '1', '4095', '1-4094']) {
      expect(parseVlanSpec(bad).error).toBeTruthy()
      expect(parseVlanSpec(bad).ids).toEqual([])
    }
  })

  it('writes ids back as ranges', () => {
    expect(specOf([1102, 1100, 1101, 1110])).toBe('1100-1102,1110')
    expect(specOf([1100])).toBe('1100')
    expect(specOf([])).toBe('')
  })

  it('counts the pool by state and offers only free VLANs for removal', () => {
    const rows = [{ state: 'free', vlan: 1100 }, { state: 'leased', vlan: 1101 }, { state: 'quarantined', vlan: 1102 }, { state: 'free', vlan: 1103 }]
    expect(poolSummary(rows)).toEqual({ total: 4, free: 2, leased: 1, quarantined: 1 })
    expect(removable(rows).map(r => r.vlan)).toEqual([1100, 1103])
    expect(poolSummary(undefined).total).toBe(0)
  })

  it('shows when a VLAN was leased or quarantined', () => {
    expect(sinceOf({ state: 'leased', leased: 'a', quarantined: 'b' })).toBe('a')
    expect(sinceOf({ state: 'quarantined', leased: 'a', quarantined: 'b' })).toBe('b')
    expect(sinceOf({ state: 'free' })).toBeNull()
  })

  it('measures a script in UTF-8 bytes and refuses one over 64 KiB', () => {
    expect(byteLength('abc')).toBe(3)
    expect(byteLength('é')).toBe(2)
    expect(byteLength('€')).toBe(3)
    expect(scriptProblem({ name: 'x', body: 'true', isNew: true })).toBeNull()
    expect(scriptProblem({ name: 'x', body: 'a'.repeat(SCRIPT_MAX_BYTES), isNew: true })).toBeNull()
    expect(scriptProblem({ name: 'x', body: 'a'.repeat(SCRIPT_MAX_BYTES + 1), isNew: true })).toMatch(/64 KiB/)
    expect(scriptProblem({ name: 'x', body: '€'.repeat(21846), isNew: true })).toMatch(/64 KiB/)
  })

  it('checks the name only for a new script, and the timeout always', () => {
    expect(scriptProblem({ name: 'bad name', body: 'true', isNew: true })).toMatch(/1 to 64/)
    expect(scriptProblem({ name: '', body: 'true', isNew: false })).toBeNull()
    expect(scriptProblem({ name: 'x', body: '  ', isNew: true })).toMatch(/empty/)
    expect(scriptProblem({ name: 'x', body: 'true', timeoutsec: 301, isNew: true })).toMatch(/1 to 300/)
    expect(scriptProblem({ name: 'x', body: 'true', timeoutsec: 0, isNew: true })).toMatch(/1 to 300/)
    expect(scriptProblem({ name: 'x', body: 'true', timeoutsec: 300, isNew: true })).toBeNull()
  })

  it('sends a create with the name and an update with the id of the version being edited', () => {
    const form = { id: 'v1', name: ' smb ', description: 'd', interpreter: 'sh', timeoutsec: 120, body: 'true' }
    expect(scriptRequest(form, true)).toEqual({ name: 'smb', body: 'true', description: 'd', interpreter: 'sh', timeoutsec: 120 })
    expect(scriptRequest(form, false)).toEqual({ id: 'v1', body: 'true', description: 'd', interpreter: 'sh', timeoutsec: 120 })
    expect(scriptRequest({ name: 'a', description: '', body: 'x', interpreter: '', timeoutsec: '' }, true)).toEqual({ name: 'a', body: 'x' })
  })

  it('finds the message of a failed API call', () => {
    expect(errorText({ response: { data: { addrecoverylabvlansresponse: { errortext: 'No VLAN was added. VLAN 300 is never used for a lab' } } } })).toMatch(/VLAN 300/)
    expect(errorText(new Error('boom'))).toBe('boom')
    expect(errorText(null)).toBe('The request failed')
  })

  it('lists the pool, counts it by state and removes only the free VLANs that are selected', async () => {
    getAPI.mockResolvedValue({
      listrecoverylabvlansresponse: {
        recoverylabvlan: [
          { id: 'a', vlan: 1100, state: 'free' }, { id: 'b', vlan: 1101, state: 'leased', runid: 'r1', verificationjobname: 'nightly' },
          { id: 'c', vlan: 1102, state: 'free' }, { id: 'd', vlan: 1103, state: 'quarantined', reason: 'teardown incomplete' }, { id: 'e', vlan: 1104, state: 'free' }
        ]
      }
    })
    postAPI.mockResolvedValue({})
    const vm = page()
    vm.loadVlans()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listRecoveryLabVlans', {})
    expect(vm.summary).toEqual({ total: 5, free: 3, leased: 1, quarantined: 1 })
    vm.selected = ['a', 'c', 'e']
    expect(vm.removeSpec).toBe('1100,1102,1104')
    vm.removeSelected()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('removeRecoveryLabVlans', { vlans: '1100,1102,1104' })
    expect(vm.$message.success).toHaveBeenCalled()
  })

  it('drops a selection that stopped being free when the list reloads', async () => {
    getAPI.mockResolvedValue({ listrecoverylabvlansresponse: { recoverylabvlan: [{ id: 'a', vlan: 1100, state: 'leased' }, { id: 'b', vlan: 1101, state: 'free' }] } })
    const vm = page()
    vm.selected = ['a', 'b']
    vm.loadVlans()
    await flush()
    expect(vm.selected).toEqual(['b'])
  })

  it('adds a range as typed, and sends nothing while the list is invalid', async () => {
    getAPI.mockResolvedValue({ listrecoverylabvlansresponse: {} })
    postAPI.mockResolvedValue({})
    const vm = page()
    vm.addSpec = '11x0'
    expect(vm.addCheck.error).toBeTruthy()
    vm.addVlans()
    expect(postAPI).not.toHaveBeenCalled()
    vm.addSpec = '1102, 1100-1101'
    vm.addVisible = true
    vm.addVlans()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('addRecoveryLabVlans', { vlans: '1100-1102' })
    expect(vm.addVisible).toBe(false)
  })

  it('shows the server\'s reason when the pool refuses a VLAN', async () => {
    postAPI.mockRejectedValue({ response: { data: { addrecoverylabvlansresponse: { errortext: 'No VLAN was added. VLAN 1050 is inside the guest VLAN range 1001-1099' } } } })
    const vm = page()
    vm.addSpec = '1050'
    vm.addVisible = true
    vm.addVlans()
    await flush()
    expect(vm.$message.error).toHaveBeenCalledWith(expect.stringContaining('guest VLAN range'))
    expect(vm.addVisible).toBe(true)
    expect(vm.saving).toBe(false)
  })

  it('creates a script with its name, and edits one as the next version without a name', async () => {
    getAPI.mockResolvedValue({ listrecoverylabscriptsresponse: {} })
    postAPI.mockResolvedValue({})
    const vm = page()
    vm.openScript(null)
    vm.form.name = 'smb-check'
    vm.form.body = 'smbclient -L //$RL_IP -N'
    vm.saveScript()
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('createRecoveryLabScript', { name: 'smb-check', body: 'smbclient -L //$RL_IP -N', interpreter: 'sh', timeoutsec: 300 })
    vm.openScript({ id: 'v1', name: 'smb-check', description: 'd', interpreter: 'sh', timeoutsec: 120, body: 'true', version: 1 })
    expect(vm.form.version).toBe(1)
    vm.form.body = 'false'
    vm.saveScript()
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('updateRecoveryLabScript', { id: 'v1', body: 'false', description: 'd', interpreter: 'sh', timeoutsec: 120 })
  })

  it('does not send a script that is too large or has a bad name', () => {
    const vm = page()
    vm.openScript(null)
    vm.form.name = 'bad name'
    vm.form.body = 'true'
    vm.saveScript()
    vm.form.name = 'ok'
    vm.form.body = 'a'.repeat(SCRIPT_MAX_BYTES + 1)
    vm.saveScript()
    expect(postAPI).not.toHaveBeenCalled()
    expect(vm.scriptCheck).toMatch(/64 KiB/)
  })

  it('loads every version of a script when its row is opened, once', async () => {
    getAPI.mockResolvedValue({ listrecoverylabscriptsresponse: { recoverylabscript: [{ id: 'v2', version: 2 }, { id: 'v1', version: 1 }] } })
    const vm = page()
    vm.onExpand(true, { id: 'v2', name: 'smb-check' })
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listRecoveryLabScripts', { name: 'smb-check', versions: true })
    expect(vm.versions['smb-check'].length).toBe(2)
    vm.onExpand(false, { id: 'v2', name: 'smb-check' })
    vm.onExpand(true, { id: 'v2', name: 'smb-check' })
    expect(getAPI).toHaveBeenCalledTimes(1)
  })

  it('deletes a script by the id of the version shown', async () => {
    getAPI.mockResolvedValue({ listrecoverylabscriptsresponse: {} })
    postAPI.mockResolvedValue({})
    const vm = page()
    vm.removeScript({ id: 'v2', name: 'smb-check' })
    await flush()
    expect(postAPI).toHaveBeenCalledWith('deleteRecoveryLabScript', { id: 'v2' })
  })
})
