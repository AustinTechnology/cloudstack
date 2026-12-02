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

import { backupKind, needsOwner, formatPrice, formatMiB, setInformCommand, chunkCount, toBase64, uploadInChunks, CHUNK_BYTES } from '@/views/network/unifios/unifiosModel'

jest.mock('@/api', () => ({ getAPI: jest.fn(() => Promise.resolve({})), postAPI: jest.fn(() => Promise.resolve({})) }))

describe('UniFi OS model', () => {
  it('takes the backup kind from the extension and hides the owner for .unifi', () => {
    expect(backupKind('site.UNF')).toBe('unf')
    expect(backupKind('console.unifi')).toBe('unifi')
    expect(backupKind('site.zip')).toBe('')
    expect(needsOwner('new')).toBe(true)
    expect(needsOwner('unf')).toBe(true)
    expect(needsOwner('unifi')).toBe(false)
  })

  it('formats price, memory and the set-inform command', () => {
    expect(formatPrice('20.000000')).toBe('$20.00')
    expect(formatPrice('')).toBe('')
    expect(formatMiB(2048)).toBe('2 GiB')
    expect(formatMiB(1200)).toBe('1200 MiB')
    expect(setInformCommand({ informurl: 'http://a.example:8080/inform' })).toBe('set-inform http://a.example:8080/inform')
    expect(setInformCommand({})).toBe('')
  })

  it('keeps a chunk of base64 under 700 KiB', () => {
    const full = toBase64(new Uint8Array(CHUNK_BYTES))
    expect(full.length).toBeLessThanOrEqual(700 * 1024)
    expect(chunkCount(0)).toBe(1)
    expect(chunkCount(CHUNK_BYTES)).toBe(1)
    expect(chunkCount(CHUNK_BYTES + 1)).toBe(2)
  })

  it('sends chunks in order, the first with the file facts and the last flagged', async () => {
    const size = CHUNK_BYTES * 2 + 10
    const bytes = new Uint8Array(size).map((_, i) => i % 251)
    const calls = []
    const send = jest.fn(async (p) => {
      calls.push(p)
      return { uploadid: 'u-1', state: p.last ? 'complete' : 'uploading' }
    })
    const progress = []
    const reply = await uploadInChunks(bytes.buffer, 'a.unf', 'abc', send, (d, t) => progress.push([d, t]))
    expect(reply.state).toBe('complete')
    expect(calls.map(c => c.idx)).toEqual([0, 1, 2])
    expect(calls.map(c => c.last)).toEqual([false, false, true])
    expect(calls[0]).toMatchObject({ filename: 'a.unf', size, sha256: 'abc' })
    expect(calls[0].uploadid).toBeUndefined()
    expect(calls[1].uploadid).toBe('u-1')
    expect(calls[2].uploadid).toBe('u-1')
    expect(calls[1].filename).toBeUndefined()
    expect(progress).toEqual([[1, 3], [2, 3], [3, 3]])
    // the chunks decode back to the original bytes
    const back = Buffer.concat(calls.map(c => Buffer.from(c.secretchunk, 'base64')))
    expect(Buffer.compare(back, Buffer.from(bytes))).toBe(0)
  })
})
