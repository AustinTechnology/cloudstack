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

// Pure arithmetic of the Overview page (DESIGN 12.2): the last 7 days of runs, the verified percentage per customer, what is running and queued.

export const RESULTS = ['Verified', 'Verified with warnings', 'Not verified', 'Error', 'Cancelled']
const PASSED = ['Verified', 'Verified with warnings']
// A cancelled run says nothing about the backup, and a dry run restored nothing: neither counts towards the percentage.
const COUNTED = ['Verified', 'Verified with warnings', 'Not verified', 'Error']

// The API writes dates as 2026-12-02T09:00:00+0800; not every engine reads the missing colon.
export function toDate (s) {
  if (!s) {
    return null
  }
  const d = new Date(String(s).replace(/([+-]\d{2})(\d{2})$/, '$1:$2'))
  return isNaN(d.getTime()) ? null : d
}

export function within (runs, now, days) {
  const from = now.getTime() - days * 86400000
  return runs.filter(r => {
    const d = toDate(r.queued)
    return d && d.getTime() >= from && d.getTime() <= now.getTime() + 60000
  })
}

// The day a date falls on in the given zone, as yyyy-mm-dd.
export function dayOf (date, zone) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(date)
}

// One row per day, oldest first, today last, with a count per result (and in progress).
export function perDay (runs, now, days, zone) {
  const rows = []
  const index = {}
  for (let i = days - 1; i >= 0; i--) {
    const key = dayOf(new Date(now.getTime() - i * 86400000), zone)
    index[key] = { day: key, total: 0, inprogress: 0 }
    RESULTS.forEach(r => { index[key][r] = 0 })
    rows.push(index[key])
  }
  runs.forEach(r => {
    const d = toDate(r.queued)
    const row = d && index[dayOf(d, zone)]
    if (!row) {
      return
    }
    row.total++
    if (RESULTS.includes(r.result)) {
      row[r.result]++
    } else {
      row.inprogress++
    }
  })
  return rows
}

export function isDry (r) {
  return r.dryrun === true || r.dryrun === 'true'
}

// Per customer (domain): counted runs, verified runs and the percentage; null percentage when nothing was counted. Lowest percentage first, so a customer to look at is on top.
export function perCustomer (runs) {
  const by = {}
  runs.forEach(r => {
    const name = r.domain || r.domainid || '-'
    const c = by[name] || (by[name] = { domain: name, runs: 0, counted: 0, verified: 0, failed: 0, last: null })
    c.runs++
    if (!isDry(r) && COUNTED.includes(r.result)) {
      c.counted++
      if (PASSED.includes(r.result)) {
        c.verified++
      } else {
        c.failed++
      }
    }
    const t = toDate(r.queued)
    if (t && (!c.last || t > toDate(c.last.queued))) {
      c.last = r
    }
  })
  return Object.values(by).map(c => ({
    ...c,
    percent: c.counted === 0 ? null : Math.round(100 * c.verified / c.counted),
    lastresult: c.last ? c.last.result : null
  })).sort((a, b) => (a.percent === null ? 101 : a.percent) - (b.percent === null ? 101 : b.percent) || a.domain.localeCompare(b.domain))
}

export function overallPercent (runs) {
  const counted = runs.filter(r => !isDry(r) && COUNTED.includes(r.result))
  if (counted.length === 0) {
    return null
  }
  return Math.round(100 * counted.filter(r => PASSED.includes(r.result)).length / counted.length)
}

export function runningNow (runs) {
  return runs.filter(r => r.phase && r.phase !== 'DONE' && r.phase !== 'QUEUED')
}

export function queuedNow (runs) {
  return runs.filter(r => r.phase === 'QUEUED')
}

export function failures (runs) {
  return runs.filter(r => !isDry(r) && (r.result === 'Not verified' || r.result === 'Error')).length
}

export function summarise (runs, now, zone) {
  const week = within(runs, now, 7)
  return {
    week,
    total: week.length,
    percent: overallPercent(week),
    failed: failures(week),
    running: runningNow(runs),
    queued: queuedNow(runs),
    days: perDay(week, now, 7, zone),
    customers: perCustomer(week)
  }
}

// Width of one segment of a day's bar, in percent of the busiest day.
export function barWidth (n, max) {
  return max <= 0 ? 0 : Math.round(100 * n / max)
}

export function percentColor (p) {
  if (p === null || p === undefined) {
    return 'default'
  }
  if (p >= 95) {
    return 'green'
  }
  return p >= 80 ? 'gold' : 'red'
}
