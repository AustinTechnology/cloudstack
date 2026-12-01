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

import { reactive } from 'vue'
import { callAPI, postAPI } from '@/api'
import { hasApi } from './access'
import { listOf, dateOnly } from './util'

// Tenant ownership (DESIGN 4): every trunk, number, dialplan and PBX belongs to a domain through a dated assignment, which drives billing and,
// later, what the tenant may manage itself. Admins always see who owns what (blank = Unassigned) and can assign or change it.

export const UNASSIGNED = 'Unassigned'

// Offered by API, like every Voice action: createVoiceAssignment is Root Admin only.
export function isVoiceAdmin () {
  return hasApi('createVoiceAssignment')
}

// The Tenant column. VoiceFrame shows "Unassigned" for an empty cell of a column marked `tenant`.
export function tenantColumn (dataIndex = 'domain') {
  return { title: 'Tenant', dataIndex, tenant: true, sorter: (a, b) => String(a[dataIndex] || '').localeCompare(String(b[dataIndex] || '')) }
}

const state = reactive({ domains: [], domainsLoading: false, history: [], historyLoading: false })

function loadDomains () {
  if (state.domains.length || state.domainsLoading) return
  state.domainsLoading = true
  callAPI('listDomains', { listall: true, details: 'min' })
    .then(json => {
      state.domains = ((json.listdomainsresponse || {}).domain || []).map(d => ({ value: d.id, label: d.path || d.name })).sort((a, b) => a.label.localeCompare(b.label))
    })
    .catch(() => { state.domains = [] })
    .finally(() => { state.domainsLoading = false })
}

function loadHistory (subjectType, key) {
  state.history = []
  if (!hasApi('listVoiceAssignments')) return
  state.historyLoading = true
  callAPI('listVoiceAssignments', { subjecttype: subjectType })
    .then(json => {
      state.history = listOf(json, 'listVoiceAssignments', 'voiceassignment').filter(a => a.subjectkey === key && !a.voided)
    })
    .catch(() => { state.history = [] })
    .finally(() => { state.historyLoading = false })
}

export function historyText (rows) {
  if (!rows.length) return 'No earlier assignments.'
  return 'Assignments: ' + rows.map(a => (a.domain || a.domainid) + ' from ' + dateOnly(a.validfrom) + (a.validto ? ' to ' + dateOnly(a.validto) : '')).join('; ')
}

// YYYY-MM-DD (the browser's date input) to the start of that day in AWST, the operators' time zone, in the API's timezone date format.
export function awstStart (day) {
  return day + 'T00:00:00+0800'
}

function todayAwst () {
  return new Date().toLocaleDateString('en-CA', { timeZone: 'Australia/Perth' })
}

// The "Assign to domain" / "Change domain" detail action. `keyOf(record)` is the assignment key (DESIGN 4: SIP user or carrier id, E.164 number
// or range pattern, dialplan id, PBX uuid). A change ends the current assignment on the chosen day and starts the new one: nothing is overwritten.
export function assignAction ({ subjectType, keyOf, nameOf = keyOf, noun, domainOf = r => r.domainid, domainNameOf = r => r.domain, show, note }) {
  return {
    key: 'assigndomain',
    label: r => (r && domainOf(r) ? 'Change domain' : 'Assign to domain'),
    icon: 'team-outlined',
    scope: 'detail',
    api: 'createVoiceAssignment',
    show,
    modal: r => ({
      title: (domainOf(r) ? 'Change the domain of ' : 'Assign ') + noun + ' ' + nameOf(r) + (domainOf(r) ? '' : ' to a domain'),
      text: (domainOf(r) ? 'Currently: ' + domainNameOf(r) + '. ' : 'Currently unassigned. ') +
        'The assignment is dated: from the chosen day (00:00 AWST) its calls, usage and billing belong to the new domain, and the earlier owner is kept in the history.' +
        (note ? '\n' + note(r) : ''),
      okText: domainOf(r) ? 'Change domain' : 'Assign',
      onOpen: () => { loadDomains(); loadHistory(subjectType, keyOf(r)) },
      fields: [
        {
          name: 'domainid',
          label: 'Domain',
          type: 'select',
          required: true,
          options: () => state.domains.filter(d => d.value !== domainOf(r)),
          loading: () => state.domainsLoading,
          help: () => (state.historyLoading ? 'Loading the assignment history…' : historyText(state.history))
        },
        { name: 'validfrom', label: 'From (AWST day)', type: 'date', required: true, default: todayAwst }
      ]
    }),
    run: async (r, v) => {
      const params = { subjecttype: subjectType, subjectkey: keyOf(r), domainid: v.domainid, validfrom: awstStart(v.validfrom) }
      if (domainOf(r)) params.replace = true
      await postAPI('createVoiceAssignment', params)
      const label = (state.domains.find(d => d.value === v.domainid) || {}).label || v.domainid
      return { message: noun.charAt(0).toUpperCase() + noun.slice(1) + ' ' + nameOf(r) + ' assigned to ' + label + ' from ' + v.validfrom }
    }
  }
}
