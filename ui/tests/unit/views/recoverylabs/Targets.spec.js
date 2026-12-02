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

import { DEFAULT_FORM, countChecks, formFor, parseChecks, paramsFor, readinessColor, rootOf } from '@/views/recoverylabs/targets'
import recoverylabs from '@/config/section/recoverylabs'
import NotInstalled from '@/views/recoverylabs/components/NotInstalled.vue'

jest.mock('@/api', () => ({ getAPI: jest.fn(() => Promise.resolve({})), postAPI: jest.fn(() => Promise.resolve({})) }))
jest.mock('@/store', () => ({ getters: { apis: {} } }))

describe('Recovery Labs Targets page', () => {
  it('is the page behind the Targets menu entry, gated on the list API, and no longer a "not installed" stub', () => {
    const e = recoverylabs.children.find(c => c.name === 'recoverylabtarget')
    expect(e.permission).toEqual(['listRecoveryLabTargets'])
    expect(e.component.value).toBeDefined()
    expect(e.component.value).not.toBe(NotInstalled)
  })

  it('reads the check lines of the last test, one level each', () => {
    const checks = parseChecks('OK: Proxmox API answers, version 9.0.3\nWARN: Restore storage p0.hdd is Ceph: not proven here\nFAIL: The token lacks VM.Console on /pool/recoverylabs\n\nChanged since the last test')
    expect(checks.map(c => c.level)).toEqual(['OK', 'WARN', 'FAIL', 'INFO'])
    expect(checks[2].text).toBe('The token lacks VM.Console on /pool/recoverylabs')
    expect(countChecks(checks)).toEqual({ ok: 1, warn: 1, fail: 1 })
    expect(parseChecks(null)).toEqual([])
    expect(parseChecks('')).toEqual([])
  })

  it('colours the readiness', () => {
    expect(readinessColor('Ready')).toBe('green')
    expect(readinessColor('Not ready')).toBe('red')
    expect(readinessColor('Unknown')).toBe('default')
  })

  it('starts an add form from the design defaults and an edit form from the row, with the secret empty', () => {
    expect(formFor(null)).toEqual(DEFAULT_FORM)
    expect(DEFAULT_FORM.pool).toBe('recoverylabs')
    expect(DEFAULT_FORM.vmidmin).toBe(990000)
    expect(DEFAULT_FORM.vmidmax).toBe(990999)
    expect(DEFAULT_FORM.stagingstorage).toBe('veeam-restore')
    const f = formFor({ name: 'P3 labs', kind: 'proxmox', pveapi: 'https://p3', tokenid: 'lab@pve!rl', hastokensecret: true, pool: 'p', vmidmin: 1000, vmidmax: 2000, tag: 't', bridge: 'vmbr1', maxconcurrentruns: 3 })
    expect(f.tokensecret).toBe('')
    expect(f.pool).toBe('p')
    expect(f.vmidmax).toBe(2000)
  })

  it('sends the secret only when one was typed, and only by the add and update parameters', () => {
    const add = paramsFor({ ...DEFAULT_FORM, name: ' P3 ', pveapi: 'https://p3', tokenid: 'lab@pve!rl', tokensecret: 'typed' }, null)
    expect(add.tokensecret).toBe('typed')
    expect(add.name).toBe('P3')
    expect(add.kind).toBe('proxmox')
    expect(add.id).toBeUndefined()
    const keep = paramsFor({ ...DEFAULT_FORM, name: 'P3', tokensecret: '' }, 'uuid-1')
    expect(keep.tokensecret).toBeUndefined()
    expect(keep.id).toBe('uuid-1')
    expect(keep.kind).toBeUndefined()
  })

  it('lets an edit clear a storage or the template, and leaves other empty fields out', () => {
    const p = paramsFor({ ...DEFAULT_FORM, name: 'P3', restorestorage: '', verifiertemplate: '', stagingstorage: '', clusterid: undefined }, 'uuid-1')
    expect(p.restorestorage).toBe('')
    expect(p.verifiertemplate).toBe('')
    expect(p.stagingstorage).toBe('')
    expect(p.clusterid).toBeUndefined()
    const a = paramsFor({ ...DEFAULT_FORM, name: 'P3', restorestorage: '' }, null)
    expect(a.restorestorage).toBeUndefined()
    expect(a.validatessl).toBe(false)
  })

  it('sends the worker by its UUID, and an emptied worker on edit as a blank so it is cleared', () => {
    expect(paramsFor({ ...DEFAULT_FORM, name: 'P3', workerid: '3a0235fe-2f25-4160-b0e1-61eebd3b54f8' }, null).workerid).toBe('3a0235fe-2f25-4160-b0e1-61eebd3b54f8')
    expect(paramsFor({ ...DEFAULT_FORM, name: 'P3' }, null).workerid).toBeUndefined()
    expect(paramsFor({ ...DEFAULT_FORM, name: 'P3', workerid: undefined }, 'uuid-1').workerid).toBe('')
    expect(formFor({ name: 'P3', workerid: 'w-uuid' }).workerid).toBe('w-uuid')
  })

  it('finds the rows under the command\'s response key', () => {
    expect(rootOf({ listrecoverylabtargetsresponse: { recoverylabtarget: [{ id: 'a' }] } }, 'listRecoveryLabTargets').recoverylabtarget.length).toBe(1)
    expect(rootOf(null, 'listRecoveryLabTargets')).toEqual({})
  })
})
