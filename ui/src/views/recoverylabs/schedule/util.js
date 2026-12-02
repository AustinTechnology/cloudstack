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

// Pure helpers of the Schedules page and the job's Schedules tab (DESIGN 3.5). The server is the authority on a cron; these only shape what is shown and sent.

const DAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday']

// The cron presets offered in the form. Every one is at least an hour apart, the minimum the server enforces.
export const PRESETS = [
  { key: 'nightly', cron: '0 2 * * *' },
  { key: 'weekly', cron: '0 3 * * 0' },
  { key: 'monthly', cron: '0 4 1 * *' }
]

// Where an error message is in an API failure.
export function errorText (e) {
  const d = e && e.response && e.response.data
  if (d) {
    const k = Object.keys(d)[0]
    if (k && d[k] && d[k].errortext) {
      return d[k].errortext
    }
  }
  return (e && (e.message || e.toString())) || 'The request failed'
}

export function fields (cron) {
  return (cron || '').trim().split(/\s+/).filter(f => f !== '')
}

// null when the text is plausible, else the reason. The server checks the rest (ranges, the minimum gap).
export function cronProblem (cron) {
  const n = fields(cron).length
  if (n === 0) {
    return 'empty'
  }
  return n === 5 ? null : 'fields'
}

const two = (v) => String(v).padStart(2, '0')

// A plain-English reading of the common cron shapes, as { key, params } for $t, or null for anything else (the raw cron is shown then).
export function describeCron (cron) {
  const f = fields(cron)
  if (f.length !== 5) {
    return null
  }
  const [min, hour, dom, mon, dow] = f
  const num = /^\d{1,2}$/
  if (num.test(min) && num.test(hour)) {
    const time = two(hour) + ':' + two(min)
    if (dom === '*' && mon === '*' && dow === '*') {
      return { key: 'label.recoverylabs.schedule.every.day', params: { time } }
    }
    if (dom === '*' && mon === '*' && /^[0-7]$/.test(dow)) {
      return { key: 'label.recoverylabs.schedule.every.weekday', params: { day: DAYS[Number(dow) % 7], time } }
    }
    if (num.test(dom) && mon === '*' && dow === '*') {
      return { key: 'label.recoverylabs.schedule.every.month', params: { day: Number(dom), time } }
    }
  }
  if (num.test(min) && hour === '*' && dom === '*' && mon === '*' && dow === '*') {
    return { key: 'label.recoverylabs.schedule.every.hour', params: { minute: two(min) } }
  }
  return null
}

export function cronText (cron, t) {
  const d = describeCron(cron)
  return d ? t(d.key, d.params) : cron
}

export function stateColor (state) {
  return state === 'Active' ? 'green' : 'orange'
}

export function resultColor (result) {
  if (result === 'Verified') {
    return 'green'
  }
  if (result === 'Verified with warnings') {
    return 'gold'
  }
  if (result === 'Not verified' || result === 'Error') {
    return 'red'
  }
  return 'default'
}

// A Root Admin and a Domain Admin are offered the create command; a User is not (the server also refuses a Domain Admin whose domain has the switch off).
export function canManage (apis) {
  return !!(apis && apis.createRecoveryLabSchedule)
}

// The request of the create or update form. A blank window is left to the server's default.
export function scheduleRequest (form, isNew) {
  const p = { cron: fields(form.cron).join(' ') }
  if (isNew) {
    p.verificationjobid = form.jobid
  } else {
    p.id = form.id
  }
  if (form.windowendminutes !== undefined && form.windowendminutes !== null && form.windowendminutes !== '') {
    p.windowendminutes = form.windowendminutes
  }
  p.state = form.state
  return p
}

// Why the form cannot be sent yet, or null.
export function formProblem (form, isNew) {
  if (isNew && !form.jobid) {
    return 'job'
  }
  const c = cronProblem(form.cron)
  if (c) {
    return c
  }
  const w = form.windowendminutes
  if (w !== undefined && w !== null && w !== '' && (!Number.isInteger(Number(w)) || Number(w) < 5 || Number(w) > 1440)) {
    return 'window'
  }
  return null
}
