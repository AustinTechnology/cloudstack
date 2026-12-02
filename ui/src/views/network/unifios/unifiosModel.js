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

// Pure helpers for the UniFi OS pages (DESIGN 6, 7). No Vue and no API calls, so they are easy to check on their own.

// Raw bytes per upload chunk. 512 KiB is 699,052 base64 characters: under the 700 KiB (716,800) the design allows, and with the
// form-encoding of "+", "/" and "=" still well inside CloudStack's 1 MiB request.content.size (DESIGN 6.2).
export const CHUNK_BYTES = 512 * 1024

// Statuses (core 13.4, exact text) that mean the console can be opened or is still coming up.
export const OPEN_STATUSES = ['Running', 'Degraded', 'Updating']
export const BUSY_STATUSES = ['Creating', 'Starting', 'Updating']
// States of a controller that can no longer change by itself, so the wizard can stop polling.
export const SETTLED_STATUSES = ['Running', 'Degraded', 'Error', 'Setup required', 'Stopped']

export function backupKind (filename) {
  const n = (filename || '').toLowerCase()
  if (n.endsWith('.unf')) return 'unf'
  if (n.endsWith('.unifi')) return 'unifi'
  return ''
}

// The start choice of the wizard step 2: new, unf or unifi. The password fields are for new and .unf only (DESIGN 6.1: a .unifi
// restore keeps the backup's own owner).
export function needsOwner (start) {
  return start !== 'unifi'
}

// A price string from the offering list ("20.000000") as "$20.00 / month ex GST". Customers see this for every size (review Q5).
export function formatPrice (v) {
  const n = Number(v)
  if (v === undefined || v === null || v === '' || Number.isNaN(n)) return ''
  return '$' + n.toFixed(2)
}

export function formatMiB (mib) {
  const n = Number(mib)
  if (!n) return ''
  return n % 1024 === 0 ? (n / 1024) + ' GiB' : n + ' MiB'
}

export function formatSize (bytes) {
  const n = Number(bytes)
  if (!n && n !== 0) return ''
  if (n >= 1024 * 1024) return (n / 1024 / 1024).toFixed(1) + ' MiB'
  if (n >= 1024) return (n / 1024).toFixed(0) + ' KiB'
  return n + ' B'
}

export function setInformCommand (controller) {
  return controller && controller.informurl ? 'set-inform ' + controller.informurl : ''
}

export function chunkCount (size) {
  return Math.max(1, Math.ceil(size / CHUNK_BYTES))
}

export function toBase64 (bytes) {
  let s = ''
  const step = 0x8000
  for (let i = 0; i < bytes.length; i += step) {
    s += String.fromCharCode.apply(null, bytes.subarray(i, i + step))
  }
  return btoa(s)
}

export async function sha256Hex (buffer) {
  const digest = await crypto.subtle.digest('SHA-256', buffer)
  return Array.from(new Uint8Array(digest)).map(b => b.toString(16).padStart(2, '0')).join('')
}

// Sends a file as ordered chunks (DESIGN 6.2). `send` is uploadChunk; `onProgress(done, total)` is called after each chunk.
// The first call carries filename, size and sha256; later ones carry uploadid. Resolves with the final response (state "complete").
export async function uploadInChunks (buffer, filename, sha256, send, onProgress) {
  const bytes = new Uint8Array(buffer)
  const total = chunkCount(bytes.length)
  let uploadid
  let reply
  for (let idx = 0; idx < total; idx++) {
    const part = bytes.subarray(idx * CHUNK_BYTES, Math.min(bytes.length, (idx + 1) * CHUNK_BYTES))
    const params = { idx, secretchunk: toBase64(part), last: idx === total - 1 }
    if (idx === 0) {
      Object.assign(params, { filename, size: bytes.length, sha256 })
    } else {
      params.uploadid = uploadid
    }
    reply = await send(params)
    uploadid = reply.uploadid
    if (onProgress) onProgress(idx + 1, total)
  }
  return reply
}
