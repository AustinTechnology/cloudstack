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

import Workers from '@/views/recoverylabs/Workers.vue'
import EvidenceTab from '@/views/recoverylabs/EvidenceTab.vue'
import recoverylabs from '@/config/section/recoverylabs'
import NotInstalled from '@/views/recoverylabs/components/NotInstalled.vue'
import {
  downloadTarget, fileSummary, formatSize, groupByVm, isWeaker, methodLabel, shortHash, storeParams, workerNextStep, workerStateColor
} from '@/views/recoverylabs/evidence'

const mockGet = jest.fn(() => Promise.resolve({}))
const mockPost = jest.fn(() => Promise.resolve({}))
jest.mock('@/api', () => ({
  getAPI: (...args) => mockGet(...args),
  postAPI: (...args) => mockPost(...args)
}))

beforeEach(() => {
  mockGet.mockReset()
  mockPost.mockReset()
  mockGet.mockResolvedValue({})
  mockPost.mockResolvedValue({})
})

describe('evidence helpers', () => {
  it('says in words how a proof was obtained, and flags the weaker ones', () => {
    expect(methodLabel('offline-rbd')).toMatch(/restored disk/)
    expect(methodLabel('flr')).toBe('From restore point, not from restored VM')
    expect(isWeaker({ method: 'qga' })).toBe(true)
    expect(isWeaker({ method: 'flr' })).toBe(true)
    expect(isWeaker({ method: 'offline-qcow2' })).toBe(false)
    expect(methodLabel('something-new')).toBe('something-new')
  })

  it('formats sizes and short hashes', () => {
    expect(['', null, undefined, 0, 1023, 1024, 1536, 5 * 1024 * 1024].map(formatSize)).toEqual(['', '', '', '0 B', '1023 B', '1.0 KiB', '1.5 KiB', '5.0 MiB'])
    expect(shortHash('abcdef0123456789abcdef')).toBe('abcdef012345')
    expect(shortHash(null)).toBe('')
  })

  it('groups evidence by VM, screenshots and file proofs apart, and keeps the manifest at run level', () => {
    const g = groupByVm([
      { id: 'm', kind: 'manifest', name: 'manifest.json' },
      { id: 's1', kind: 'screenshot', vmname: 'web01' },
      { id: 'f1', kind: 'file', vmname: 'web01' },
      { id: 's2', kind: 'screenshot', vmname: 'db01' },
      { id: 'f2', kind: 'file', vmname: 'web01' }
    ])
    expect(g.vms.map(v => v.vm)).toEqual(['web01', 'db01'])
    expect(g.vms[0].screenshots.map(e => e.id)).toEqual(['s1'])
    expect(g.vms[0].files.map(e => e.id)).toEqual(['f1', 'f2'])
    expect(g.runLevel.map(e => e.id)).toEqual(['m'])
    expect(groupByVm(null)).toEqual({ vms: [], runLevel: [] })
  })

  it('summarises a file proof with its size and whole-file hash', () => {
    expect(fileSummary({ filesize: 2048, filesha256: 'a'.repeat(64) })).toBe('2.0 KiB · sha256 aaaaaaaaaaaa')
    expect(fileSummary({})).toBe('')
  })

  it('colours worker states and says what to do next', () => {
    expect(['Ready', 'Limited', 'Pending', 'Untrusted', 'Failed', 'x'].map(workerStateColor)).toEqual(['green', 'orange', 'blue', 'red', 'red', 'default'])
    expect(workerNextStep({ hostkey: '', state: 'Pending' })).toMatch(/pin/)
    expect(workerNextStep({ hostkey: 'k', state: 'Untrusted' })).toMatch(/not the allowed one/)
    expect(workerNextStep({ hostkey: 'k', state: 'Ready' })).toBe('')
  })

  it('sends only what the admin typed to the store, and the keys only when typed', () => {
    expect(storeParams({ endpoint: 'https://rgw', publicendpoint: '', region: 'default', validatessl: true, accesskey: '', secretkey: '' })).toEqual({
      endpoint: 'https://rgw', region: 'default', validatessl: true
    })
    expect(storeParams({ endpoint: '', publicendpoint: '', validatessl: false, accesskey: 'AK', secretkey: 'SK' })).toEqual({ validatessl: false, accesskey: 'AK', secretkey: 'SK' })
    expect(storeParams({ publicendpoint: '' }, { publicendpoint: true })).toEqual({ publicendpoint: '' })
  })

  it('turns a download response into a link or a data URL', () => {
    expect(downloadTarget({ delivery: 'presigned', url: 'https://rgw/x' })).toEqual({ url: 'https://rgw/x' })
    expect(downloadTarget({ delivery: 'streamed', content: 'QUJD', contenttype: 'image/png', name: 's.png' })).toEqual({ dataUrl: 'data:image/png;base64,QUJD', filename: 's.png' })
    expect(downloadTarget({ delivery: 'streamed' })).toBeNull()
    expect(downloadTarget(null)).toBeNull()
  })
})

describe('the Recovery Labs section finds the evidence lane files', () => {
  it('shows the real Workers page, not the not-installed page, and adds the Evidence tab to a run', () => {
    const workers = recoverylabs.children.find(c => c.name === 'recoverylabworker')
    expect(workers.component.value).not.toBe(NotInstalled)
    expect(workers.permission).toEqual(['listRecoveryLabWorkers'])
    const run = recoverylabs.children.find(c => c.name === 'recoverylabrun')
    expect(run.tabs.map(t => t.name)).toContain('recoverylabs.evidence')
  })
})

describe('Workers page', () => {
  const vm = (extra = {}) => ({
    ...Workers.data.call({ $t: k => k }),
    ...Workers.methods,
    $t: k => k,
    $message: { success: jest.fn() },
    $notifyError: jest.fn(),
    fetchStore: jest.fn(() => Promise.resolve()),
    fetchWorkers: jest.fn(),
    ...extra
  })

  it('saves the store with a POST that carries the typed keys and nothing the admin left blank', async () => {
    const v = vm()
    v.storeForm = { endpoint: 'https://rgw.example', publicendpoint: '', region: '', validatessl: true, accesskey: 'AK-typed', secretkey: '' }
    v.touched = {}
    await v.saveStore()
    expect(mockPost).toHaveBeenCalledWith('updateRecoveryLabEvidenceStore', { endpoint: 'https://rgw.example', validatessl: true, accesskey: 'AK-typed' })
    expect(mockGet).not.toHaveBeenCalled()
  })

  it('never puts a stored key in the form it opens (the keys are write-only)', () => {
    const v = vm()
    v.store = { endpoint: 'https://rgw', hasaccesskey: true, hassecretkey: true, accesskey: 'LEAK', secretkey: 'LEAK' }
    v.openStore()
    expect(v.storeForm.accesskey).toBe('')
    expect(v.storeForm.secretkey).toBe('')
  })

  it('reads the saved settings without touching the bucket', async () => {
    mockGet.mockResolvedValueOnce({ testrecoverylabevidencestoreresponse: { endpoint: 'e', bucket: 'b' } })
    const v = vm()
    await Workers.methods.fetchStore.call(v)
    expect(mockGet).toHaveBeenCalledWith('testRecoveryLabEvidenceStore', { settingsonly: true })
    expect(v.store.bucket).toBe('b')
  })

  it('pins only when asked to', async () => {
    const v = vm()
    await v.test({ id: 'w1' }, false)
    expect(mockPost).toHaveBeenLastCalledWith('testRecoveryLabWorker', { id: 'w1', pin: undefined })
    await v.test({ id: 'w1' }, true)
    expect(mockPost).toHaveBeenLastCalledWith('testRecoveryLabWorker', { id: 'w1', pin: true })
  })

  it('adds a worker with the typed fields and edits with the id and a key rotation flag', async () => {
    const v = vm()
    v.form = { name: 'rl-worker-p3', host: '10.0.0.5', port: 22, sshuser: '', hostkey: '', pyzsha256: '', rotatekey: false }
    await v.saveWorker()
    expect(mockPost).toHaveBeenLastCalledWith('addRecoveryLabWorker', { name: 'rl-worker-p3', host: '10.0.0.5', port: 22, sshuser: undefined, hostkey: undefined, pyzsha256: undefined })
    v.editing = { id: 'w1' }
    v.form.rotatekey = true
    await v.saveWorker()
    expect(mockPost.mock.calls[mockPost.mock.calls.length - 1][1]).toMatchObject({ id: 'w1', rotatekey: true })
  })
})

describe('Evidence tab', () => {
  const vm = () => ({
    ...EvidenceTab.data.call({ $t: k => k }),
    ...EvidenceTab.methods,
    resource: { id: 'run-1' },
    $notifyError: jest.fn()
  })

  it('lists by run id and shows screenshots without a click', async () => {
    const items = [
      { id: 'e1', kind: 'screenshot', vmname: 'web01' },
      { id: 'e2', kind: 'file', vmname: 'web01' },
      { id: 'e3', kind: 'screenshot', vmname: 'web01', purged: '2027-03-01' }
    ]
    mockGet.mockResolvedValueOnce({ listrecoverylabevidenceresponse: { recoverylabevidence: items } })
    mockPost.mockResolvedValue({ downloadrecoverylabevidenceresponse: { delivery: 'streamed', content: 'QUJD', contenttype: 'image/png', name: 'screenshot.png' } })
    const v = vm()
    v.show = jest.fn()
    await v.fetch()
    expect(mockGet).toHaveBeenCalledWith('listRecoveryLabEvidence', { runid: 'run-1' })
    expect(v.items).toHaveLength(3)
    expect(v.show.mock.calls.map(c => c[0].id)).toEqual(['e1'])
  })

  it('fetches content with a POST (up to 16 MiB of Base64 does not go in a URL) and turns a screenshot into a data URL', async () => {
    mockPost.mockResolvedValue({ downloadrecoverylabevidenceresponse: { delivery: 'streamed', content: 'QUJD', contenttype: 'image/png', name: 'screenshot.png' } })
    const v = vm()
    await v.show({ id: 'e1' })
    expect(mockPost).toHaveBeenCalledWith('downloadRecoveryLabEvidence', { id: 'e1' })
    expect(v.images.e1).toBe('data:image/png;base64,QUJD')
  })

  it('uses the presigned link when the bucket has a public endpoint', async () => {
    mockPost.mockResolvedValue({ downloadrecoverylabevidenceresponse: { delivery: 'presigned', url: 'https://rgw.example/x?sig=1' } })
    const v = vm()
    await v.show({ id: 'e2' })
    expect(v.images.e2).toBe('https://rgw.example/x?sig=1')
  })
})
