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

import { getAPI, postAPI } from '@/api'

// Thin wrappers over the File Shares API (DESIGN 4-9). List responses are read by their object name, which is the one core, shares,
// snapshots and identity give their response classes.

export function asArray (v) {
  if (v === undefined || v === null) return []
  return Array.isArray(v) ? v : [v]
}

export async function listFileServer (id) {
  const json = await getAPI('listFileServers', { id, listall: true })
  return asArray(json.listfileserversresponse.fileserver)[0]
}

export async function listShares (fileserverid) {
  const json = await getAPI('listFileShares', { fileserverid, listall: true })
  return asArray(json.listfilesharesresponse.fileshare)
}

export async function listSnapshots (fileserverid) {
  const json = await getAPI('listFileServerSnapshots', { fileserverid, listall: true })
  return asArray(json.listfileserversnapshotsresponse.fileserversnapshot)
}

export async function getSnapshotPolicy (fileserverid) {
  const json = await getAPI('listFileServerSnapshotPolicy', { fileserverid })
  return asArray(json.listfileserversnapshotpolicyresponse.fileserversnapshotpolicy)[0]
}

export async function listHistory (id) {
  const json = await getAPI('listFileServerHistory', { id, listall: true })
  return asArray(json.listfileserverhistoryresponse.fileserverevent)
}

export async function listJobs (id, state) {
  const params = { id }
  if (state) params.state = state
  const json = await getAPI('listFileServerJobs', params)
  return asArray(json.listfileserverjobsresponse.fileserverjob)
}

export async function testDirectory (id, realm) {
  const params = { id }
  if (realm) params.realm = realm
  const json = await postAPI('testFileServerDomain', params)
  return json.testfileserverdomainresponse.directorytest
}

// A secret never goes in a URL: postAPI sends it in the body and the parameter is called "password" so the server masks it.
export async function joinDomain (params) {
  const json = await postAPI('joinFileServerDomain', params)
  return json.joinfileserverdomainresponse.fileserverjob
}

export async function leaveDomain (params) {
  const json = await postAPI('leaveFileServerDomain', params)
  return json.leavefileserverdomainresponse.fileserverjob
}

// Waits for an async API job. Resolves with the job result, rejects with the error text.
export function waitForJob (jobid, intervalMs = 2000, maxMs = 30 * 60 * 1000) {
  const started = Date.now()
  return new Promise((resolve, reject) => {
    const tick = () => {
      getAPI('queryAsyncJobResult', { jobid }).then(json => {
        const r = json.queryasyncjobresultresponse
        if (r.jobstatus === 1) return resolve(r.jobresult)
        if (r.jobstatus === 2) {
          const res = r.jobresult || {}
          return reject(new Error(res.errortext || (res.cserrorcode ? 'error ' + res.cserrorcode : 'failed')))
        }
        if (Date.now() - started > maxMs) return reject(new Error('timeout'))
        setTimeout(tick, intervalMs)
      }).catch(reject)
    }
    tick()
  })
}

// Waits for a file server job (join, leave) to leave Running and resolves with it; the caller reads state and result. The command
// answers without an id when the job was still queued behind another, so then the newest job of that kind since `since` is taken.
export function waitForFileServerJob (serverId, jobId, kind, since, intervalMs = 3000, maxMs = 20 * 60 * 1000) {
  const started = Date.now()
  return new Promise((resolve, reject) => {
    const tick = () => {
      listJobs(serverId).then(jobs => {
        let job
        if (jobId) {
          job = jobs.find(j => j.id === jobId)
        } else {
          job = jobs.filter(j => j.kind === kind && new Date(j.created).getTime() >= since - 60000)
            .sort((a, b) => new Date(b.created) - new Date(a.created))[0]
        }
        if (job && job.state !== 'Running') return resolve(job)
        if (!job && jobId) return reject(new Error('job not found'))
        if (Date.now() - started > maxMs) return reject(new Error('timeout'))
        setTimeout(tick, intervalMs)
      }).catch(reject)
    }
    tick()
  })
}
