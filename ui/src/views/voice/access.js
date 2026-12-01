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

import store from '@/store'

// Gating is by API, never by role name: an action is offered when the logged-in user's role allows the API behind it
// (DESIGN 8.1). The server still enforces ownership, the per-domain switches and the limits.
export function hasApi (name) {
  return !name || !!(store.getters.apis && store.getters.apis[name])
}

export function canUse (action, record) {
  if (!hasApi(action.api)) return false
  return action.perm ? !!action.perm(record) : true
}
