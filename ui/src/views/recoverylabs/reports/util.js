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
// Logic of the Recovery Labs reports pages (Reports.vue, ReportTab.vue), kept apart so it is tested without a browser.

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

export function reportList (json) {
  return (json && json.listrecoverylabreportsresponse && json.listrecoverylabreportsresponse.recoverylabreport) || []
}

// The single object of a downloadRecoveryLabReport response, whether the server nests it under its object name or not.
export function downloadOf (json) {
  const r = json && json.downloadrecoverylabreportresponse
  return (r && (r.recoverylabreportdownload || r)) || null
}

export function reportOf (json, command) {
  const r = json && json[command.toLowerCase() + 'response']
  return (r && (r.recoverylabreport || r)) || null
}

const RESULT_COLORS = { Verified: 'green', 'Verified with warnings': 'orange', 'Not verified': 'red', Error: 'red', Cancelled: 'default' }
export function resultColor (result) {
  return RESULT_COLORS[result] || 'default'
}

const HALO_COLORS = { none: 'default', dry_run: 'orange', sent: 'green', failed: 'red', off: 'default' }
export function haloColor (state) {
  return HALO_COLORS[state] || 'default'
}

// The locale key of a Halo note state, so the page shows words and not the stored code.
export function haloKey (state) {
  return 'label.recoverylabs.reports.halo.state.' + (HALO_COLORS[state] ? state : 'none')
}

export function kindKey (kind) {
  return kind === 'monthly' ? 'label.recoverylabs.reports.kind.monthly' : 'label.recoverylabs.reports.kind.run'
}

// A calendar month, as the server reads it: YYYY-MM.
export function periodError (period) {
  return /^\d{4}-(0[1-9]|1[0-2])$/.test(period || '') ? null : 'period'
}

// Last month in AWST (UTC+8, no daylight saving), the server's default for a monthly report.
export function previousMonth (now) {
  const awst = new Date((now || new Date()).getTime() + 8 * 3600 * 1000)
  let y = awst.getUTCFullYear()
  let m = awst.getUTCMonth() // 0-based: this month, so the previous month is m (1-based)
  if (m === 0) {
    y -= 1
    m = 12
  }
  return y + '-' + String(m).padStart(2, '0')
}

// The parameters of generateRecoveryLabReport for what the form holds, or null when it is not complete.
export function generateRequest (form) {
  if (form.kind === 'run') {
    return form.runid ? { runid: form.runid } : null
  }
  if (!form.domainid || periodError(form.period)) {
    return null
  }
  return { domainid: form.domainid, period: form.period }
}

// A run can have a report once it is done and was not a dry run.
export function runReportable (run) {
  return !!run && run.phase === 'DONE' && !run.dryrun
}

// What the Customer column shows: the Halo client when there is one, else the domain.
export function customerOf (report) {
  return report.haloclientname || report.domain || ''
}

// What the Subject column shows: the job of a run report, the month of a monthly one.
export function subjectOf (report) {
  return report.kind === 'monthly' ? report.period : (report.verificationjobname || '') + (report.period ? ' (' + report.period + ')' : '')
}

export function canSend (apis) {
  return !!apis && 'sendRecoveryLabReportToHalo' in apis
}

export function canGenerate (apis) {
  return !!apis && 'generateRecoveryLabReport' in apis
}

// The download name, with anything a file system dislikes removed.
export function safeName (name) {
  return (name || 'report.html').replace(/[^A-Za-z0-9._-]+/g, '_')
}
