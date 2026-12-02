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

// Thin wrappers over the UniFi OS API (DESIGN 2.2, core 13.4). List responses are read by the object names core gives its response
// classes: unifioscontroller, unifiosoffering, unifiosrelease, unifioscontrollerevent, unifioscluster.

export function asArray (v) {
  if (v === undefined || v === null) return []
  return Array.isArray(v) ? v : [v]
}

export async function listController (id) {
  const json = await getAPI('listUniFiOSControllers', { id })
  return asArray(json.listunifioscontrollersresponse.unifioscontroller)[0]
}

export async function listOfferings () {
  const json = await getAPI('listUniFiOSControllerOfferings', {})
  return asArray(json.listunifioscontrollerofferingsresponse.unifiosoffering)
}

export async function listReleases () {
  const json = await getAPI('listUniFiOSReleases', {})
  return asArray(json.listunifiosreleasesresponse.unifiosrelease)
}

export async function listEvents (id) {
  const json = await getAPI('listUniFiOSControllerEvents', { id })
  return asArray(json.listunifioscontrollereventsresponse.unifioscontrollerevent)
}

export async function checkName (name) {
  const json = await getAPI('checkUniFiOSControllerName', { name })
  return json.checkunifioscontrollernameresponse.unifiosnamecheck
}

export async function createController (params) {
  // POST, so the owner password stays out of the URL.
  const json = await postAPI('createUniFiOSController', params)
  return json.createunifioscontrollerresponse.unifioscontroller
}

export async function uploadChunk (params) {
  const json = await postAPI('uploadUniFiOSControllerBackup', params)
  return json.uploadunifioscontrollerbackupresponse.unifiosupload
}
