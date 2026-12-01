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

import { assignAction, awstStart, historyText, isVoiceAdmin, tenantColumn } from '@/views/voice/tenant'
import voice from '@/config/section/voice'

// jest.mock is hoisted above the imports; the factories only read mockPost when called
const mockPost = jest.fn(() => Promise.resolve({}))
jest.mock('@/api', () => ({
  callAPI: jest.fn(() => Promise.resolve({})),
  postAPI: (...args) => mockPost(...args)
}))
jest.mock('@/store', () => ({ getters: { apis: { createVoiceAssignment: {}, listVoiceAssignments: {} } } }))

describe('Voice tenant ownership', () => {
  it('marks the Tenant column so an empty owner shows as Unassigned', () => {
    const c = tenantColumn('domainname')
    expect(c.title).toBe('Tenant')
    expect(c.dataIndex).toBe('domainname')
    expect(c.tenant).toBe(true)
  })

  it('is an admin feature, offered by the createVoiceAssignment API', () => {
    expect(isVoiceAdmin()).toBe(true)
  })

  it('dates an assignment from the start of the AWST day', () => {
    expect(awstStart('2026-12-01')).toBe('2026-12-01T00:00:00+0800')
  })

  it('lists the earlier owners', () => {
    expect(historyText([])).toBe('No earlier assignments.')
    expect(historyText([{ domain: 'Acme', validfrom: '2026-09-28T00:00:00+0800', validto: '2026-12-01T00:00:00+0800' }])).toMatch(/^Assignments: Acme from .* to /)
  })

  it('assigns an unowned number, and changes an owned one with replace=true', async () => {
    const a = assignAction({ subjectType: 'did', noun: 'number', keyOf: r => r.number })
    expect(a.label({ number: '61800000000' })).toBe('Assign to domain')
    expect(a.label({ number: '61800000000', domainid: 'd1' })).toBe('Change domain')

    await a.run({ number: '61800000000' }, { domainid: 'd2', validfrom: '2026-12-01' })
    expect(mockPost).toHaveBeenLastCalledWith('createVoiceAssignment', { subjecttype: 'did', subjectkey: '61800000000', domainid: 'd2', validfrom: '2026-12-01T00:00:00+0800' })

    await a.run({ number: '61800000000', domainid: 'd1' }, { domainid: 'd2', validfrom: '2026-12-01' })
    expect(mockPost.mock.calls[mockPost.mock.calls.length - 1][1].replace).toBe(true)
  })

  it('gates Voice Offerings with a list API first, so opening the page never calls createVoiceOffering', () => {
    const offerings = voice.children.find(c => c.name === 'voiceofferings')
    expect(offerings.permission[0]).toBe('listVoiceOfferings')
    voice.children.forEach(c => expect(c.permission[0]).toMatch(/^list/))
  })
})
