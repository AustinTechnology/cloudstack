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

import { defaultName, flagsOf, matchCandidates, requestOf, splitSearch, withoutLocation } from '@/views/voice/ipnd'
import voice from '@/config/section/voice'

jest.mock('@/api', () => ({ callAPI: jest.fn(() => Promise.resolve({})), postAPI: jest.fn(() => Promise.resolve({})) }))
jest.mock('@/store', () => ({ getters: { apis: {} } }))

describe('Voice emergency locations', () => {
  it('has a menu entry gated on the list API', () => {
    const e = voice.children.find(c => c.name === 'voiceemergency')
    expect(e.permission).toEqual(['listVoiceEmergencyLocations'])
    expect(e.title).toBe('label.voice.emergency')
  })

  it('flags missing fields, upload errors, shared, duplicate, stale and unused locations', () => {
    expect(flagsOf({}).length).toBe(0)
    expect(flagsOf({ missingfields: 'contact', unused: true, stale: true }).map(f => f.key)).toEqual(['missing', 'stale', 'unused'])
    expect(flagsOf({ shared: true, duplicate: true, uploaderrors: 'x' }).map(f => f.key)).toEqual(['upload', 'shared', 'duplicate'])
  })

  it('counts geographic numbers without a location, not 13/1300/1800', () => {
    const n = withoutLocation([{ number: '1', kind: 'geographic' }, { number: '2', kind: '1300' }, { number: '3', kind: 'geographic', ipndlocationid: 'x' }])
    expect(n.map(x => x.number)).toEqual(['1'])
  })

  it('names a location "Customer, LOCALITY, STATE" from the picked candidate', () => {
    const c = { parts: JSON.stringify({ locality_name: 'WELLARD', state_territory_code: 'WA' }) }
    expect(defaultName('AUSTINTECHNOLOGY', c)).toBe('Austintechnology, WELLARD, WA')
    expect(defaultName('', {})).toBe('')
  })

  it('sends a picked candidate as LocID + parts, and the manual path as LocID + free text', () => {
    const picked = requestOf({ candidate: { locid: 'LOC000000000001', parts: '{"road_number_1":"79"}', formatted: '79 X PARADE', source: 'carbon' }, name: ' N ', contactname: 'C', contactphone: '08 1' })
    expect(picked).toEqual({ name: 'N', contactname: 'C', contactphone: '08 1', locid: 'LOC000000000001', locsource: 'carbon', parts: '{"road_number_1":"79"}', formatted: '79 X PARADE' })
    const manual = requestOf({ manual: true, locid: 'loc000000000002', address: ' 1 Y St ', name: 'N', contactname: 'C', contactphone: '1' })
    expect(manual.locid).toBe('LOC000000000002')
    expect(manual.address).toBe('1 Y St')
    expect(manual.parts).toBeUndefined()
  })

  it('separates the candidates from the busy/manual status row', () => {
    const { candidates, status } = splitSearch([{ locid: 'LOC1' }, { state: 'busy', retryafter: 30, message: 'busy' }])
    expect(candidates.length).toBe(1)
    expect(status.state).toBe('busy')
    expect(matchCandidates({ matchcandidates: '[{"locid":"LOC1"}]' })[0].locid).toBe('LOC1')
    expect(matchCandidates({ matchcandidates: 'bad' })).toEqual([])
  })
})
