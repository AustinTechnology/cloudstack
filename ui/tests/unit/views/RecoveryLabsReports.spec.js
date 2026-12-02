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
import {
  canGenerate, canSend, customerOf, downloadOf, errorText, generateRequest, haloColor, haloKey, kindKey, periodError, previousMonth, reportList, reportOf,
  resultColor, runReportable, safeName, subjectOf
} from '@/views/recoverylabs/reports/util'
import recoverylabs from '@/config/section/recoverylabs'
import Reports from '@/views/recoverylabs/Reports.vue'
import ReportTab from '@/views/recoverylabs/ReportTab.vue'
import ReportViewer from '@/views/recoverylabs/reports/ReportViewer.vue'
import { getAPI, postAPI } from '@/api'
import fs from 'fs'
import path from 'path'

jest.mock('@/api', () => ({ getAPI: jest.fn(), postAPI: jest.fn() }))

const flush = () => new Promise(resolve => setTimeout(resolve))

// A component is imported (so its template is compiled by vue-jest) and its data, computed values and methods are driven on a plain object, as the other view specs do.
function mount (comp, extra) {
  const ctx = {
    $t: (k, p) => k + (p ? JSON.stringify(p) : ''),
    $message: { error: jest.fn(), success: jest.fn() },
    $notifyError: jest.fn(),
    $toLocaleDate: (d) => d,
    $store: { getters: { apis: {} } },
    $emit: jest.fn(),
    ...extra
  }
  const vm = Object.assign(ctx, comp.data.call(ctx), comp.methods)
  Object.keys(comp.computed || {}).forEach(k => Object.defineProperty(vm, k, { get: () => comp.computed[k].call(vm) }))
  return vm
}

const report = (o) => ({ id: 'r-1', kind: 'run', name: 'run-1.html', result: 'Not verified', haloclientname: 'Acme Pty Ltd', domain: 'ACME', verificationjobname: 'nightly', period: '2026-12', ...o })

describe('Recovery Labs reports: logic', () => {
  it('reads a list, a download and an action response, nested or not', () => {
    expect(reportList({ listrecoverylabreportsresponse: { count: 1, recoverylabreport: [{ id: 'a' }] } })).toEqual([{ id: 'a' }])
    expect(reportList({ listrecoverylabreportsresponse: {} })).toEqual([])
    expect(reportList(null)).toEqual([])
    expect(downloadOf({ downloadrecoverylabreportresponse: { recoverylabreportdownload: { content: '<p>' } } })).toEqual({ content: '<p>' })
    expect(downloadOf({ downloadrecoverylabreportresponse: { content: '<p>' } })).toEqual({ content: '<p>' })
    expect(downloadOf({})).toBeNull()
    expect(reportOf({ sendrecoverylabreporttohaloresponse: { recoverylabreport: { id: 'x' } } }, 'sendRecoveryLabReportToHalo')).toEqual({ id: 'x' })
  })

  it('finds the message of an API failure', () => {
    expect(errorText({ response: { data: { generaterecoverylabreportresponse: { errortext: 'The run has not finished' } } } })).toBe('The run has not finished')
    expect(errorText(new Error('boom'))).toBe('boom')
    expect(errorText(null)).toBe('The request failed')
  })

  it('colours results and Halo states, and falls back for an unknown state', () => {
    expect(resultColor('Verified')).toBe('green')
    expect(resultColor('Verified with warnings')).toBe('orange')
    expect(resultColor('Not verified')).toBe('red')
    expect(resultColor('Error')).toBe('red')
    expect(resultColor(undefined)).toBe('default')
    expect(haloColor('sent')).toBe('green')
    expect(haloColor('dry_run')).toBe('orange')
    expect(haloColor('failed')).toBe('red')
    expect(haloKey('dry_run')).toBe('label.recoverylabs.reports.halo.state.dry_run')
    expect(haloKey('weird')).toBe('label.recoverylabs.reports.halo.state.none')
    expect(kindKey('monthly')).toBe('label.recoverylabs.reports.kind.monthly')
    expect(kindKey('run')).toBe('label.recoverylabs.reports.kind.run')
  })

  it('names last month in AWST, across a year end and the AWST/UTC boundary', () => {
    expect(previousMonth(new Date('2026-12-02T01:00:00Z'))).toBe('2026-11')
    expect(previousMonth(new Date('2027-01-15T01:00:00Z'))).toBe('2026-12')
    // 30 Nov 16:30 UTC is already 1 Dec in Perth
    expect(previousMonth(new Date('2026-11-30T16:30:00Z'))).toBe('2026-11')
    expect(previousMonth(new Date('2026-11-30T15:30:00Z'))).toBe('2026-10')
  })

  it('checks the period like the server', () => {
    for (const ok of ['2026-11', '2026-01', '2026-12']) {
      expect(periodError(ok)).toBeNull()
    }
    for (const bad of ['', undefined, '2026', '2026-13', '2026-00', '26-11', '2026-1', '2026-11-01', 'November']) {
      expect(periodError(bad)).toBeTruthy()
    }
  })

  it('builds the generate request only from a complete form', () => {
    expect(generateRequest({ kind: 'run', runid: 'run-1' })).toEqual({ runid: 'run-1' })
    expect(generateRequest({ kind: 'run' })).toBeNull()
    expect(generateRequest({ kind: 'monthly', domainid: 'd-1', period: '2026-11' })).toEqual({ domainid: 'd-1', period: '2026-11' })
    expect(generateRequest({ kind: 'monthly', period: '2026-11' })).toBeNull()
    expect(generateRequest({ kind: 'monthly', domainid: 'd-1', period: '2026-1' })).toBeNull()
  })

  it('offers a report only for a finished run that was not a dry run', () => {
    expect(runReportable({ phase: 'DONE', dryrun: false })).toBe(true)
    expect(runReportable({ phase: 'DONE' })).toBe(true)
    expect(runReportable({ phase: 'DONE', dryrun: true })).toBe(false)
    expect(runReportable({ phase: 'RESTORING' })).toBe(false)
    expect(runReportable(null)).toBe(false)
  })

  it('shows the Halo client before the domain, and the job of a run or the month of a monthly report', () => {
    expect(customerOf(report())).toBe('Acme Pty Ltd')
    expect(customerOf(report({ haloclientname: undefined }))).toBe('ACME')
    expect(subjectOf(report())).toBe('nightly (2026-12)')
    expect(subjectOf(report({ kind: 'monthly', period: '2026-11' }))).toBe('2026-11')
  })

  it('gates the admin buttons on the APIs the server lets the caller use', () => {
    expect(canSend({ sendRecoveryLabReportToHalo: {} })).toBe(true)
    expect(canSend({ listRecoveryLabReports: {} })).toBe(false)
    expect(canGenerate({ generateRecoveryLabReport: {} })).toBe(true)
    expect(canGenerate(undefined)).toBe(false)
  })

  it('makes a safe file name', () => {
    expect(safeName('run-1.html')).toBe('run-1.html')
    expect(safeName('../etc/passwd')).toBe('.._etc_passwd')
    expect(safeName(undefined)).toBe('report.html')
  })
})

describe('Recovery Labs reports: menu and pages', () => {
  it('is in the menu, gated on the list API, and the run page has the Report tab', () => {
    const e = recoverylabs.children.find(c => c.name === 'recoverylabreport')
    expect(e.permission).toEqual(['listRecoveryLabReports'])
    const run = recoverylabs.children.find(c => c.name === 'recoverylabrun')
    expect(run.tabs.map(t => t.name)).toContain('recoverylabs.report')
    for (const f of ['Reports.vue', 'ReportTab.vue', 'reports/ReportTable.vue', 'reports/ReportViewer.vue', 'reports/util.js']) {
      expect(fs.existsSync(path.join(__dirname, '../../../src/views/recoverylabs/' + f))).toBe(true)
    }
  })

  it('lists reports, filtered by kind, and says nothing when the call fails', async () => {
    getAPI.mockReset()
    getAPI.mockResolvedValueOnce({ listrecoverylabreportsresponse: { recoverylabreport: [report()] } })
    const vm = mount(Reports)
    vm.kind = 'monthly'
    vm.load()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listRecoveryLabReports', { kind: 'monthly' })
    expect(vm.reports).toHaveLength(1)
    expect(vm.loading).toBe(false)
    getAPI.mockRejectedValueOnce(new Error('denied'))
    vm.kind = ''
    vm.load()
    await flush()
    expect(getAPI).toHaveBeenLastCalledWith('listRecoveryLabReports', {})
    expect(vm.reports).toEqual([])
    expect(vm.$message.error).toHaveBeenCalledWith('denied')
  })

  it('shows the admin buttons only when the generate and send APIs are there', () => {
    const customer = mount(Reports)
    expect(customer.mayGenerate).toBe(false)
    expect(customer.maySend).toBe(false)
    const admin = mount(Reports, { $store: { getters: { apis: { generateRecoveryLabReport: {}, sendRecoveryLabReportToHalo: {} } } } })
    expect(admin.mayGenerate).toBe(true)
    expect(admin.maySend).toBe(true)
  })

  it('opens the viewer to view or print', () => {
    const vm = mount(Reports)
    vm.show(report(), true)
    expect(vm.viewing).toBe(true)
    expect(vm.autoPrint).toBe(true)
    expect(vm.current.id).toBe('r-1')
    vm.show(report(), false)
    expect(vm.autoPrint).toBe(false)
  })

  it('generates a run report or a monthly report from the form and reloads', async () => {
    getAPI.mockReset()
    postAPI.mockReset()
    getAPI.mockResolvedValue({ listrecoverylabreportsresponse: { recoverylabreport: [] } })
    postAPI.mockResolvedValue({})
    const vm = mount(Reports)
    vm.form = { kind: 'run', runid: undefined, domainid: undefined, period: '2026-11' }
    vm.generate()
    expect(postAPI).not.toHaveBeenCalled()
    vm.form = { kind: 'run', runid: 'run-1' }
    vm.generate()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('generateRecoveryLabReport', { runid: 'run-1' })
    expect(vm.$message.success).toHaveBeenCalled()
    expect(vm.generateVisible).toBe(false)
    vm.form = { kind: 'monthly', domainid: 'd-1', period: '2026-11' }
    vm.generate()
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('generateRecoveryLabReport', { domainid: 'd-1', period: '2026-11' })
    expect(vm.periodBad).toBe(false)
    vm.form.period = 'nov'
    expect(vm.periodBad).toBe(true)
  })

  it('offers only finished, real runs in the generate form', () => {
    const vm = mount(Reports)
    vm.runs = [
      { id: 'a', phase: 'DONE', verificationjobname: 'nightly', domain: 'ACME', ended: 'x' },
      { id: 'b', phase: 'DONE', dryrun: true, verificationjobname: 'dry', domain: 'ACME' },
      { id: 'c', phase: 'RESTORING', verificationjobname: 'busy', domain: 'ACME' }
    ]
    expect(vm.runOptions.map(o => o.value)).toEqual(['a'])
  })

  it('sends a report to Halo and shows what the server did with it', async () => {
    getAPI.mockReset()
    postAPI.mockReset()
    getAPI.mockResolvedValue({ listrecoverylabreportsresponse: { recoverylabreport: [] } })
    postAPI.mockResolvedValue({ sendrecoverylabreporttohaloresponse: { recoverylabreport: { halonotedetail: 'dry run: nothing sent' } } })
    const vm = mount(Reports)
    vm.send(report())
    await flush()
    expect(postAPI).toHaveBeenCalledWith('sendRecoveryLabReportToHalo', { id: 'r-1' })
    expect(vm.$message.success).toHaveBeenCalledWith('dry run: nothing sent')
    postAPI.mockRejectedValueOnce({ response: { data: { x: { errortext: 'Only a Root Admin may do this' } } } })
    vm.send(report())
    await flush()
    expect(vm.$message.error).toHaveBeenCalledWith('Only a Root Admin may do this')
  })

  it('the run tab lists the reports of its run, generates only when the run is done, and polls', async () => {
    getAPI.mockReset()
    postAPI.mockReset()
    getAPI.mockResolvedValue({ listrecoverylabreportsresponse: { recoverylabreport: [report()] } })
    postAPI.mockResolvedValue({})
    const vm = mount(ReportTab, { resource: { id: 'run-1', phase: 'DONE', dryrun: false }, $store: { getters: { apis: { generateRecoveryLabReport: {} } } } })
    vm.load()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listRecoveryLabReports', { runid: 'run-1' })
    expect(vm.reports).toHaveLength(1)
    expect(vm.reportable).toBe(true)
    expect(vm.mayGenerate).toBe(true)
    vm.generate()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('generateRecoveryLabReport', { runid: 'run-1' })
    const dry = mount(ReportTab, { resource: { id: 'run-2', phase: 'DONE', dryrun: true } })
    expect(dry.reportable).toBe(false)
    expect(dry.mayGenerate).toBe(false)
  })

  it('the viewer loads the stored page, prints through its frame and saves a file', async () => {
    getAPI.mockReset()
    getAPI.mockResolvedValue({ downloadrecoverylabreportresponse: { recoverylabreportdownload: { content: '<html>hi</html>', name: 'run 1.html', sha256: 'ab' } } })
    const print = jest.fn()
    const vm = mount(ReportViewer, { report: report(), visible: true, autoPrint: false, $refs: { frame: { contentWindow: { focus: jest.fn(), print } } } })
    vm.load()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('downloadRecoveryLabReport', { id: 'r-1' })
    expect(vm.html).toBe('<html>hi</html>')
    expect(vm.loading).toBe(false)
    vm.print()
    expect(print).toHaveBeenCalled()
    // the page runs no script: it is shown in a sandboxed frame, not written into the portal
    const src = fs.readFileSync(path.join(__dirname, '../../../src/views/recoverylabs/reports/ReportViewer.vue'), 'utf8')
    const flags = src.match(/sandbox="([^"]*)"/)
    expect(flags[1]).toBe('allow-same-origin')
    expect(src).not.toMatch(/v-html/)
  })

  it('the viewer closes and says why when the report cannot be read', async () => {
    getAPI.mockReset()
    getAPI.mockRejectedValue({ response: { data: { x: { errortext: 'The stored report does not match its recorded hash' } } } })
    const vm = mount(ReportViewer, { report: report(), visible: true, autoPrint: false })
    vm.load()
    await flush()
    expect(vm.$message.error).toHaveBeenCalledWith('The stored report does not match its recorded hash')
    expect(vm.$emit).toHaveBeenCalledWith('close')
  })
})
