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
  PRESETS, canManage, cronProblem, cronText, describeCron, errorText, formProblem, resultColor, scheduleRequest, stateColor
} from '@/views/recoverylabs/schedule/util'
import { barWidth, dayOf, overallPercent, perCustomer, perDay, percentColor, queuedNow, runningNow, summarise, toDate, within } from '@/views/recoverylabs/overview/stats'
import recoverylabs from '@/config/section/recoverylabs'
import ScheduleTable from '@/views/recoverylabs/schedule/ScheduleTable.vue'
import Overview from '@/views/recoverylabs/Overview.vue'
import Schedules from '@/views/recoverylabs/Schedules.vue'
import SchedulesTab from '@/views/recoverylabs/SchedulesTab.vue'
import { getAPI, postAPI } from '@/api'
import fs from 'fs'
import path from 'path'

jest.mock('@/api', () => ({ getAPI: jest.fn(), postAPI: jest.fn() }))

const flush = () => new Promise(resolve => setTimeout(resolve))
const t = (k, p) => k + (p ? JSON.stringify(p) : '')

// A component is driven on a plain object, as the other view specs do: its data, computed values and methods, with $t, $message and $store supplied.
function mount (comp, apis, props) {
  const ctx = { $t: t, $message: { error: jest.fn(), success: jest.fn() }, $store: { getters: { apis: apis || {} } }, $toLocaleDate: (d) => d, ...(props || {}) }
  const vm = Object.assign(ctx, comp.data.call(ctx), comp.methods)
  Object.keys(comp.computed || {}).forEach(k => Object.defineProperty(vm, k, { get: () => comp.computed[k].call(vm) }))
  return vm
}

describe('Recovery Labs schedule helpers', () => {
  it('reads the common cron shapes in plain words and leaves the rest as the cron', () => {
    expect(describeCron('0 2 * * *')).toEqual({ key: 'label.recoverylabs.schedule.every.day', params: { time: '02:00' } })
    expect(describeCron('30 14 * * 1')).toEqual({ key: 'label.recoverylabs.schedule.every.weekday', params: { day: 'Monday', time: '14:30' } })
    expect(describeCron('0 3 * * 0').params.day).toBe('Sunday')
    expect(describeCron('0 3 * * 7').params.day).toBe('Sunday')
    expect(describeCron('0 4 1 * *')).toEqual({ key: 'label.recoverylabs.schedule.every.month', params: { day: 1, time: '04:00' } })
    expect(describeCron('15 * * * *')).toEqual({ key: 'label.recoverylabs.schedule.every.hour', params: { minute: '15' } })
    expect(describeCron('0 2,14 * * *')).toBeNull()
    expect(describeCron('0 2 * *')).toBeNull()
    expect(cronText('0 2,14 * * *', t)).toBe('0 2,14 * * *')
    expect(cronText('0 2 * * *', t)).toContain('every.day')
  })

  it('checks only the field count in the browser; the server owns the rest', () => {
    expect(cronProblem('')).toBe('empty')
    expect(cronProblem('  ')).toBe('empty')
    expect(cronProblem('0 2 * *')).toBe('fields')
    expect(cronProblem('0 0 2 * * *')).toBe('fields')
    expect(cronProblem('  0   2 * * * ')).toBeNull()
    expect(cronProblem('99 99 * * *')).toBeNull()
  })

  it('offers presets that are at least an hour apart', () => {
    expect(PRESETS.map(p => p.key)).toEqual(['nightly', 'weekly', 'monthly'])
    PRESETS.forEach(p => expect(cronProblem(p.cron)).toBeNull())
  })

  it('builds the create and update requests', () => {
    expect(scheduleRequest({ jobid: 'j1', cron: ' 0  2 * * * ', windowendminutes: 90, state: 'Active' }, true))
      .toEqual({ verificationjobid: 'j1', cron: '0 2 * * *', windowendminutes: 90, state: 'Active' })
    expect(scheduleRequest({ id: 's1', cron: '0 3 * * 0', windowendminutes: null, state: 'Paused' }, false)).toEqual({ id: 's1', cron: '0 3 * * 0', state: 'Paused' })
  })

  it('says why a form cannot be sent', () => {
    expect(formProblem({ cron: '0 2 * * *', state: 'Active' }, true)).toBe('job')
    expect(formProblem({ jobid: 'j', cron: '', state: 'Active' }, true)).toBe('empty')
    expect(formProblem({ jobid: 'j', cron: '0 2 * *', state: 'Active' }, true)).toBe('fields')
    expect(formProblem({ jobid: 'j', cron: '0 2 * * *', windowendminutes: 4 }, true)).toBe('window')
    expect(formProblem({ jobid: 'j', cron: '0 2 * * *', windowendminutes: 1441 }, true)).toBe('window')
    expect(formProblem({ jobid: 'j', cron: '0 2 * * *', windowendminutes: 120 }, true)).toBeNull()
    expect(formProblem({ id: 's', cron: '0 2 * * *' }, false)).toBeNull()
  })

  it('offers changes only to a caller who has the create API', () => {
    expect(canManage({ createRecoveryLabSchedule: {}, listRecoveryLabSchedules: {} })).toBe(true)
    expect(canManage({ listRecoveryLabSchedules: {} })).toBe(false)
    expect(canManage(undefined)).toBe(false)
  })

  it('colours states and results, and finds the server message in a failure', () => {
    expect(stateColor('Active')).toBe('green')
    expect(stateColor('Paused')).toBe('orange')
    expect(resultColor('Verified')).toBe('green')
    expect(resultColor('Error')).toBe('red')
    expect(resultColor('Cancelled')).toBe('default')
    expect(errorText({ response: { data: { createrecoverylabscheduleresponse: { errortext: 'Two runs would start 30 minutes apart' } } } })).toBe('Two runs would start 30 minutes apart')
    expect(errorText(new Error('boom'))).toBe('boom')
  })
})

describe('Recovery Labs Overview arithmetic', () => {
  const now = new Date('2026-12-02T10:00:00Z') // 18:00 AWST
  const run = (o) => ({ queued: '2026-12-02T09:00:00+0800', phase: 'DONE', dryrun: false, domain: 'A', ...o })

  it('reads the API date format', () => {
    expect(toDate('2026-12-02T09:00:00+0800').toISOString()).toBe('2026-12-02T01:00:00.000Z')
    expect(toDate(null)).toBeNull()
    expect(toDate('nonsense')).toBeNull()
  })

  it('names the day in Perth, not in the browser zone', () => {
    expect(dayOf(new Date('2026-12-01T16:30:00Z'), 'Australia/Perth')).toBe('2026-12-02')
    expect(dayOf(new Date('2026-12-01T15:30:00Z'), 'Australia/Perth')).toBe('2026-12-01')
  })

  it('keeps the last 7 days', () => {
    const runs = [run({ id: 1 }), run({ id: 2, queued: '2026-11-25T09:00:00+0800' }), run({ id: 3, queued: '2026-11-26T09:00:00+0800' })]
    expect(within(runs, now, 7).map(r => r.id)).toEqual([1, 3])
  })

  it('counts runs per day, oldest first, by result', () => {
    const runs = [
      run({ result: 'Verified' }),
      run({ result: 'Error', queued: '2026-12-01T23:30:00+0800' }),
      run({ result: 'Verified', queued: '2026-12-01T10:00:00+0800' }),
      run({ result: undefined, phase: 'RESTORING' })
    ]
    const days = perDay(runs, now, 7, 'Australia/Perth')
    expect(days.map(d => d.day)).toEqual(['2026-11-26', '2026-11-27', '2026-11-28', '2026-11-29', '2026-11-30', '2026-12-01', '2026-12-02'])
    expect(days[6]).toMatchObject({ total: 2, Verified: 1, inprogress: 1 })
    expect(days[5]).toMatchObject({ total: 2, Verified: 1, Error: 1 })
    expect(days[0].total).toBe(0)
  })

  it('works out the verified percentage per customer without dry runs and cancelled runs', () => {
    const runs = [
      run({ id: 1, result: 'Verified' }),
      run({ id: 2, result: 'Verified with warnings' }),
      run({ id: 3, result: 'Error' }),
      run({ id: 4, result: 'Cancelled' }),
      run({ id: 5, result: 'Not verified', dryrun: true }),
      run({ id: 6, result: 'Verified', domain: 'B' }),
      run({ id: 7, result: 'Not verified', domain: 'C' }),
      run({ id: 8, result: 'Cancelled', domain: 'D' })
    ]
    const c = perCustomer(runs)
    expect(c.map(x => x.domain)).toEqual(['C', 'A', 'B', 'D'])
    expect(c[1]).toMatchObject({ runs: 5, counted: 3, verified: 2, failed: 1, percent: 67 })
    expect(c[0].percent).toBe(0)
    expect(c[2].percent).toBe(100)
    expect(c[3].percent).toBeNull()
    expect(overallPercent(runs)).toBe(60)
    expect(overallPercent([run({ result: 'Cancelled' })])).toBeNull()
  })

  it('tells running from queued, and summarises the week', () => {
    const runs = [
      run({ id: 1, result: 'Verified' }),
      run({ id: 2, phase: 'BOOT_GROUP', result: undefined }),
      run({ id: 3, phase: 'QUEUED', result: undefined }),
      run({ id: 4, result: 'Error', queued: '2026-11-01T09:00:00+0800' })
    ]
    expect(runningNow(runs).map(r => r.id)).toEqual([2])
    expect(queuedNow(runs).map(r => r.id)).toEqual([3])
    const s = summarise(runs, now, 'Australia/Perth')
    expect(s.total).toBe(3)
    expect(s.percent).toBe(100)
    expect(s.failed).toBe(0)
    expect(s.running.length).toBe(1)
    expect(s.queued.length).toBe(1)
    expect(s.days.length).toBe(7)
  })

  it('sizes bars and colours percentages', () => {
    expect(barWidth(5, 10)).toBe(50)
    expect(barWidth(0, 0)).toBe(0)
    expect(percentColor(100)).toBe('green')
    expect(percentColor(85)).toBe('gold')
    expect(percentColor(40)).toBe('red')
    expect(percentColor(null)).toBe('default')
  })
})

describe('Recovery Labs schedule pages', () => {
  beforeEach(() => {
    getAPI.mockReset()
    postAPI.mockReset()
  })

  it('has the files the section looks for, and the section wires them', () => {
    const dir = path.join(__dirname, '../../../src/views/recoverylabs')
    ;['Schedules.vue', 'SchedulesTab.vue', 'Overview.vue'].forEach(f => expect(fs.existsSync(path.join(dir, f))).toBe(true))
    const overview = recoverylabs.children.find(c => c.name === 'recoverylabsoverview')
    expect(overview.permission).toEqual(['listRecoveryLabRuns'])
    expect(recoverylabs.children.find(c => c.name === 'recoverylabschedule').permission).toEqual(['listRecoveryLabSchedules'])
    const job = recoverylabs.children.find(c => c.name === 'recoverylabjob')
    expect(job.tabs.map(x => x.name)).toContain('recoverylabs.schedules.tab')
    expect(Schedules.name).toBe('RecoveryLabsSchedules')
    expect(SchedulesTab.props.resource.required).toBe(true)
  })

  it('lists the schedules of the job on a job tab, and of everything on the page', async () => {
    getAPI.mockResolvedValue({ listrecoverylabschedulesresponse: { recoverylabschedule: [{ id: 's1', timezone: 'Australia/Perth' }] } })
    const tab = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: { id: 'job-1', name: 'Nightly' } })
    tab.load()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listRecoveryLabSchedules', { verificationjobid: 'job-1' })
    expect(tab.schedules.length).toBe(1)
    expect(tab.timezone).toBe('Australia/Perth')
    expect(tab.columns.some(c => c.dataIndex === 'verificationjobname')).toBe(false)
    const page = mount(ScheduleTable, {}, { job: null })
    page.load()
    await flush()
    expect(getAPI).toHaveBeenLastCalledWith('listRecoveryLabSchedules', {})
    expect(page.columns.some(c => c.dataIndex === 'verificationjobname')).toBe(true)
    expect(page.manage).toBe(false)
  })

  it('creates a schedule for the job of the tab and for a job picked on the page', async () => {
    postAPI.mockResolvedValue({})
    getAPI.mockResolvedValue({ listrecoverylabschedulesresponse: {} })
    const tab = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: { id: 'job-1', name: 'Nightly' } })
    tab.openCreate()
    expect(tab.form.jobid).toBe('job-1')
    tab.form.cron = '0 2 * * *'
    expect(tab.problem).toBeNull()
    tab.save()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('createRecoveryLabSchedule', { verificationjobid: 'job-1', cron: '0 2 * * *', windowendminutes: 120, state: 'Active' })
    expect(tab.formVisible).toBe(false)
    expect(tab.$message.success).toHaveBeenCalled()

    getAPI.mockResolvedValue({ listrecoverylabjobsresponse: { recoverylabjob: [{ id: 'j9', name: 'Weekly', domain: 'Customer A' }] }, listrecoverylabschedulesresponse: {} })
    const page = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: null })
    page.openCreate()
    await flush()
    expect(page.jobOptions).toEqual([{ value: 'j9', label: 'Weekly (Customer A)' }])
    expect(page.problem).toBe('job')
    page.save()
    expect(postAPI).toHaveBeenCalledTimes(1)
  })

  it('shows the server refusal of a cron and keeps the form open', async () => {
    postAPI.mockRejectedValue({ response: { data: { createrecoverylabscheduleresponse: { errortext: 'Two runs of this schedule would start 30 minutes apart' } } } })
    const tab = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: { id: 'job-1', name: 'Nightly' } })
    tab.openCreate()
    tab.form.cron = '*/30 * * * *'
    tab.save()
    await flush()
    expect(tab.$message.error).toHaveBeenCalledWith('Two runs of this schedule would start 30 minutes apart')
    expect(tab.formVisible).toBe(true)
    expect(tab.saving).toBe(false)
  })

  it('pauses, resumes and deletes through the commands', async () => {
    postAPI.mockResolvedValue({})
    getAPI.mockResolvedValue({ listrecoverylabschedulesresponse: {} })
    const tab = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: { id: 'job-1', name: 'Nightly' } })
    tab.toggle({ id: 's1', state: 'Active' })
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('updateRecoveryLabSchedule', { id: 's1', state: 'Paused' })
    tab.toggle({ id: 's1', state: 'Paused' })
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('updateRecoveryLabSchedule', { id: 's1', state: 'Active' })
    tab.remove({ id: 's1' })
    await flush()
    expect(postAPI).toHaveBeenLastCalledWith('deleteRecoveryLabSchedule', { id: 's1' })
  })

  it('edits the cron and window of a schedule', async () => {
    postAPI.mockResolvedValue({})
    getAPI.mockResolvedValue({ listrecoverylabschedulesresponse: {} })
    const tab = mount(ScheduleTable, { createRecoveryLabSchedule: {} }, { job: { id: 'job-1', name: 'Nightly' } })
    tab.openEdit({ id: 's1', verificationjobid: 'job-1', cron: '0 2 * * *', windowendminutes: 120, state: 'Active' })
    tab.form.cron = '0 3 * * *'
    tab.save()
    await flush()
    expect(postAPI).toHaveBeenCalledWith('updateRecoveryLabSchedule', { id: 's1', cron: '0 3 * * *', windowendminutes: 120, state: 'Active' })
  })

  it('loads the dashboard: runs for everyone, capacity and alerts only for a caller who has those APIs', async () => {
    getAPI.mockImplementation((api) => {
      if (api === 'listRecoveryLabRuns') {
        return Promise.resolve({ listrecoverylabrunsresponse: { recoverylabrun: [{ id: 'r1', queued: new Date().toISOString(), phase: 'DONE', result: 'Verified', domain: 'A' }] } })
      }
      if (api === 'listRecoveryLabCapacity') {
        return Promise.resolve({ listrecoverylabcapacityresponse: { recoverylabcapacity: [{ targetid: '1', targetname: 'p3' }] } })
      }
      return Promise.resolve({ listalertsresponse: { alert: [{ id: 'a1', description: 'x' }] } })
    })
    const customer = mount(Overview, { listRecoveryLabRuns: {} })
    customer.load()
    await flush()
    expect(getAPI.mock.calls.map(c => c[0])).toEqual(['listRecoveryLabRuns'])
    expect(customer.runs.length).toBe(1)
    expect(customer.summary.percent).toBe(100)
    expect(customer.showCapacity).toBe(false)
    expect(customer.showAlerts).toBe(false)

    getAPI.mockClear()
    const admin = mount(Overview, { listRecoveryLabRuns: {}, listRecoveryLabCapacity: {}, listAlerts: {} })
    admin.load()
    await flush()
    expect(getAPI).toHaveBeenCalledWith('listAlerts', { type: 125, pagesize: 10 })
    expect(admin.capacity.length).toBe(1)
    expect(admin.alerts.length).toBe(1)
    clearInterval(admin.timer)
  })

  it('warns when the run list is cut off at 1000', async () => {
    const many = Array.from({ length: 1000 }, (_, i) => ({ id: 'r' + i, queued: new Date().toISOString(), phase: 'DONE', result: 'Verified' }))
    getAPI.mockResolvedValue({ listrecoverylabrunsresponse: { recoverylabrun: many } })
    const o = mount(Overview, { listRecoveryLabRuns: {} })
    o.load()
    await flush()
    expect(o.truncated).toBe(true)
  })
})
