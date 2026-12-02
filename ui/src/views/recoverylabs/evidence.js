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

// Pure helpers of the evidence lane's two pages (Workers.vue, EvidenceTab.vue): labels, grouping, formatting and the download payload. They hold no
// component state, so they are unit-tested without mounting anything.

// How an artefact was obtained, in words (DESIGN 7.3). The last two are weaker proofs and are flagged in the UI.
export const METHOD_LABELS = {
  rfb: 'Console screenshot',
  'offline-rbd': 'Read from the restored disk (read-only clone)',
  'offline-qcow2': 'Read from the restored disk (Instant Recovery image)',
  qga: 'Read from the running guest (guest agent)',
  flr: 'From restore point, not from restored VM'
}

export const methodLabel = (m) => METHOD_LABELS[m] || m || ''

// A proof that did not come from the restored VM's own disk
export const isWeaker = (item) => item && (item.method === 'qga' || item.method === 'flr')

export const formatSize = (bytes) => {
  const n = Number(bytes)
  if (!Number.isFinite(n) || bytes === null || bytes === undefined || bytes === '') return ''
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KiB'
  if (n < 1024 * 1024 * 1024) return (n / 1024 / 1024).toFixed(1) + ' MiB'
  return (n / 1024 / 1024 / 1024).toFixed(1) + ' GiB'
}

export const shortHash = (h, n = 12) => h ? String(h).substring(0, n) : ''

// Evidence of one run grouped by VM: screenshots first, then file proofs. Run-level items (the manifest) are returned apart.
export const groupByVm = (items) => {
  const vms = {}
  const order = []
  const runLevel = []
  for (const e of items || []) {
    if (!e.vmname) {
      runLevel.push(e)
      continue
    }
    if (!vms[e.vmname]) {
      vms[e.vmname] = { vm: e.vmname, screenshots: [], files: [], other: [] }
      order.push(e.vmname)
    }
    const g = vms[e.vmname]
    if (e.kind === 'screenshot') g.screenshots.push(e)
    else if (e.kind === 'file') g.files.push(e)
    else g.other.push(e)
  }
  return { vms: order.map(n => vms[n]), runLevel }
}

const WORKER_COLORS = { Ready: 'green', Limited: 'orange', Pending: 'blue', Untrusted: 'red', Failed: 'red' }
export const workerStateColor = (state) => WORKER_COLORS[state] || 'default'

// What an admin should do next, per worker state
export const workerNextStep = (w) => {
  if (!w) return ''
  if (!w.hostkey) return 'Add the install line to the worker, then Test with pin to pin its host key and pyz hash.'
  if (w.state === 'Pending') return 'Test the worker.'
  if (w.state === 'Untrusted') return 'The pyz on the worker is not the allowed one. Compare the hashes, then pin or reinstall.'
  if (w.state === 'Failed') return w.lastresult || 'The last test failed.'
  if (w.state === 'Limited') return 'Screenshots work; offline file proof needs qemu-nbd, rbd, mount, blkid and root on the worker.'
  return ''
}

// Parameters of updateRecoveryLabEvidenceStore: only what the admin typed. The keys are write-only (never shown), so a blank key field keeps
// the stored one, and an empty public endpoint is sent (to clear it) only when the field was touched.
export const storeParams = (form, touched = {}) => {
  const p = {}
  for (const k of ['endpoint', 'region']) {
    if (form[k]) p[k] = form[k]
  }
  if (touched.publicendpoint || form.publicendpoint) p.publicendpoint = form.publicendpoint || ''
  if (form.validatessl !== undefined && form.validatessl !== null) p.validatessl = !!form.validatessl
  if (form.accesskey) p.accesskey = form.accesskey
  if (form.secretkey) p.secretkey = form.secretkey
  return p
}

// downloadRecoveryLabEvidence answers with a presigned URL (the bucket has a public endpoint) or with the verified content as Base64
export const downloadTarget = (resp) => {
  if (!resp) return null
  if (resp.delivery === 'presigned' && resp.url) return { url: resp.url }
  if (resp.delivery === 'streamed' && resp.content !== undefined) {
    return { dataUrl: 'data:' + (resp.contenttype || 'application/octet-stream') + ';base64,' + resp.content, filename: resp.name }
  }
  return null
}

// The proof a file artefact carries, in one line: size, whole-file hash and where it was read from
export const fileSummary = (e) => {
  const parts = []
  if (e.filesize !== undefined && e.filesize !== null) parts.push(formatSize(e.filesize))
  if (e.filesha256) parts.push('sha256 ' + shortHash(e.filesha256))
  return parts.join(' · ')
}
