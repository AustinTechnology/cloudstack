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

export function ago (ms) {
  const s = Math.max(0, Math.round(ms / 1000))
  if (s < 90) return s + ' s ago'
  if (s < 5400) return Math.round(s / 60) + ' min ago'
  if (s < 129600) return Math.round(s / 3600) + ' h ago'
  return Math.round(s / 86400) + ' days ago'
}

// Times are shown in AWST, the operators' time zone, whatever the browser's.
export function dateTime (t) {
  return t ? new Date(t).toLocaleString('en-AU', { timeZone: 'Australia/Perth', dateStyle: 'medium', timeStyle: 'short' }) : ''
}

export function dateOnly (t) {
  return t ? new Date(t).toLocaleDateString('en-AU', { timeZone: 'Australia/Perth', dateStyle: 'medium' }) : ''
}

export function duration (sec) {
  const m = Math.floor(sec / 60)
  const s = sec % 60
  return m + ':' + String(s).padStart(2, '0')
}

// Voice APIs list through the usual `<name>response` envelope; an empty list has no array at all.
export function listOf (json, apiName, key) {
  const root = json && json[apiName.toLowerCase() + 'response']
  return (root && root[key]) || []
}
