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

// Conversion between the editor's draft rows and the API's Destination JSON (spi.Destination: type, target, failoverSeconds, cidFormat,
// destinationFormat, ruri, cidHeader, progressTimeout, sipTransport, continueOnFail). Used by the numbers lane's pages and the editor.
import { DEST_TYPES, SIP_DOMAIN } from './constants'

const HOSTED = /^(\d+)@sip\.netsip\.net\.au$/

export function fromApi (d) {
  const t = DEST_TYPES.find(x => x.kind === d.type) || DEST_TYPES[0]
  let data = d.target
  if (d.type === 'TRUNK') data = d.target + '@' + SIP_DOMAIN
  return {
    type: t.value,
    data,
    transport: (d.sipTransport || 'UDP').toUpperCase(),
    inboundCid: d.cidFormat || 'E164',
    destFormat: d.destinationFormat || 'E164',
    cof: (d.continueOnFail || []).map(String),
    ruri: d.ruri || '',
    failover: d.failoverSeconds === undefined || d.failoverSeconds === null ? -1 : Number(d.failoverSeconds),
    cidHeader: d.cidHeader || 'pid',
    progressTimeout: d.progressTimeout || 3
  }
}

export function toApi (r) {
  const t = DEST_TYPES.find(x => x.value === r.type)
  const out = {
    type: t.kind,
    target: r.data,
    failoverSeconds: r.failover,
    cidFormat: r.inboundCid,
    destinationFormat: r.destFormat,
    ruri: r.ruri || '',
    cidHeader: r.cidHeader,
    progressTimeout: r.progressTimeout,
    sipTransport: r.transport,
    continueOnFail: (r.cof || []).map(String)
  }
  if (r.type === 'sip_trunk') {
    const m = HOSTED.exec(r.data)
    if (m) {
      out.target = m[1]
    } else {
      out.type = 'SIP_URI'
    }
  }
  return out
}
