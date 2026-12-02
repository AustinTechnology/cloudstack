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

// Helpers shared by the Licensing pages (core owns this file).
export function listOf (json, apiName, key) {
  const root = json && json[apiName.toLowerCase() + 'response']
  return (root && root[key]) || []
}

export function errText (e) {
  return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
}

export function dateTime (t) {
  return t ? new Date(t).toLocaleString('en-AU', { timeZone: 'Australia/Perth', dateStyle: 'medium', timeStyle: 'short' }) : ''
}

export function num (v) {
  return v === undefined || v === null || v === '' ? '' : Number(v).toLocaleString('en-AU', { maximumFractionDigits: 4 })
}

export function today () {
  return new Date().toISOString().slice(0, 10)
}

export function daysAgo (n) {
  return new Date(Date.now() - n * 86400000).toISOString().slice(0, 10)
}

export const REASONS = ['declared', 'byol_lm', 'byol_fvb', 'bundled', 'internal', 'eval', 'other']
