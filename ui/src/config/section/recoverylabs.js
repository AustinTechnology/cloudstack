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
import { shallowRef, defineAsyncComponent } from 'vue'
import NotInstalled from '@/views/recoverylabs/components/NotInstalled.vue'

// Top-level Recovery Labs menu (router.js, after Voice). There is no section-level `permission`: every child names the list API that decides whether it
// shows, so a customer loses the admin pages by role alone and the menu hides itself when nothing is allowed. Core owns this file and the stock list
// pages below (Jobs, Runs, Labs, Sources, Orphans, Capacity). Every other page is a lane's: it is found by file name in views/recoverylabs/<Name>.vue and
// shows a "not installed" page until the lane lands, so lanes never edit this file. A lane's tab on a core page is found the same way and is left out of
// the tab list until its file exists. Paths in require.context are relative: webpack resolves the @/ alias but Jest does not, and router.js imports every
// section, so an aliased context would break every UI unit suite.
const views = require.context('../../views/recoverylabs', false, /^\.\/[A-Z][A-Za-z]+\.vue$/)

const present = (name) => views.keys().includes('./' + name + '.vue')
const page = (name) => shallowRef(present(name) ? defineAsyncComponent(() => import('@/views/recoverylabs/' + name + '.vue')) : NotInstalled)
// A tab owned by a lane: [] until the lane's file exists
const laneTab = (tabName, file) => present(file)
  ? [{ name: tabName, component: shallowRef(defineAsyncComponent(() => import('@/views/recoverylabs/' + file + '.vue'))) }]
  : []

const detailsTab = { name: 'details', component: shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue'))) }
const historyTab = { name: 'recoverylabs.history', component: shallowRef(defineAsyncComponent(() => import('@/views/recoverylabs/components/HistoryTab.vue'))) }
const runVmsTab = { name: 'recoverylabs.vms', component: shallowRef(defineAsyncComponent(() => import('@/views/recoverylabs/components/RunVmsTab.vue'))) }

const sourceArgs = ['name', 'kind', 'url', 'username', 'password', 'pveextensionid', 'vspc', 'maxconcurrentrestores', 'ccsite', 'copymethod']
const labArgs = ['name', 'targetid', 'networktemplate', 'maxvms', 'maxvcpu', 'maxramgb', 'maxdiskgb', 'maxconcurrentruns', 'nodeaffinity', 'verifier']
const jobArgs = ['name', 'domainid', 'sourceid', 'labid', 'haloclientid', 'restorepointpolicy', 'maxrpagehours', 'failurepolicy', 'halonotes', 'retentiondays',
  'state', 'vms']
const jobMapping = {
  sourceid: { api: 'listRecoveryLabSources' },
  labid: { api: 'listRecoveryLabs' },
  failurepolicy: { options: ['stop_dependents', 'continue'] },
  halonotes: { options: ['on_failure', 'always', 'off'] },
  state: { options: ['Enabled', 'Disabled'] }
}

export default {
  name: 'recoverylabs',
  title: 'label.recoverylabs',
  icon: 'security-scan-outlined',
  children: [
    { name: 'recoverylabsoverview', title: 'label.recoverylabs.overview', icon: 'dashboard-outlined', permission: ['listRecoveryLabRuns'], component: page('Overview') },
    {
      name: 'recoverylabjob',
      title: 'label.recoverylabs.jobs',
      icon: 'check-circle-outlined',
      docHelp: '',
      permission: ['listRecoveryLabJobs'],
      columns: ['name', 'domain', 'sourcename', 'labname', 'vmcount', 'lastresult', 'laststatus', 'lastrun', 'state'],
      details: ['name', 'id', 'domain', 'haloclientid', 'sourcename', 'labname', 'restorepointpolicy', 'maxrpagehours', 'failurepolicy', 'halonotes', 'retentiondays',
        'state', 'vmcount', 'vms', 'created'],
      tabs: [detailsTab, ...laneTab('recoverylabs.schedules.tab', 'SchedulesTab'), historyTab],
      actions: [
        {
          api: 'startRecoveryLabRun',
          icon: 'caret-right-outlined',
          label: 'label.recoverylabs.run.start',
          message: 'message.recoverylabs.run.start',
          dataView: true,
          args: ['dryrun'],
          mapping: { verificationjobid: { value: (record) => record.id } }
        },
        { api: 'createRecoveryLabJob', icon: 'plus-outlined', label: 'label.recoverylabs.job.create', listView: true, args: jobArgs, mapping: jobMapping },
        { api: 'updateRecoveryLabJob', icon: 'edit-outlined', label: 'label.recoverylabs.job.update', dataView: true, args: jobArgs.filter(a => a !== 'domainid'), mapping: jobMapping },
        {
          api: 'deleteRecoveryLabJob',
          icon: 'delete-outlined',
          label: 'label.recoverylabs.job.delete',
          message: 'message.recoverylabs.job.delete',
          dataView: true,
          popup: true
        }
      ]
    },
    {
      name: 'recoverylabrun',
      title: 'label.recoverylabs.runs',
      icon: 'history-outlined',
      docHelp: '',
      permission: ['listRecoveryLabRuns'],
      columns: ['verificationjobname', 'domain', 'trigger', 'status', 'result', 'phase', 'started', 'durationseconds'],
      details: ['id', 'verificationjobname', 'domain', 'labname', 'sourcename', 'trigger', 'startedby', 'status', 'result', 'phase', 'queuereason', 'message', 'vlan', 'dryrun',
        'teardownincomplete', 'queued', 'started', 'ended', 'durationseconds', 'manifestsha256'],
      tabs: [detailsTab, runVmsTab, ...laneTab('recoverylabs.evidence', 'EvidenceTab'), ...laneTab('recoverylabs.report', 'ReportTab'), historyTab],
      actions: [
        {
          api: 'cancelRecoveryLabRun',
          icon: 'close-circle-outlined',
          label: 'label.recoverylabs.run.cancel',
          message: 'message.recoverylabs.run.cancel',
          dataView: true,
          popup: true,
          show: (record) => ['In Progress', 'Input Required'].includes(record.status) && record.phase !== 'DONE'
        }
      ]
    },
    { name: 'recoverylabschedule', title: 'label.recoverylabs.schedules', icon: 'schedule-outlined', permission: ['listRecoveryLabSchedules'], component: page('Schedules') },
    { name: 'recoverylabreport', title: 'label.recoverylabs.reports', icon: 'file-text-outlined', permission: ['listRecoveryLabReports'], component: page('Reports') },
    { name: 'recoverylabfailover', title: 'label.recoverylabs.failover', icon: 'swap-outlined', permission: ['listRecoveryLabFailoverPlans'], component: page('FailoverPlans') },
    {
      name: 'recoverylab',
      title: 'label.recoverylabs.labs',
      icon: 'cluster-outlined',
      docHelp: '',
      permission: ['listRecoveryLabs'],
      columns: ['name', 'targetname', 'networktemplate', 'maxvms', 'maxvcpu', 'maxramgb', 'maxconcurrentruns'],
      details: ['name', 'id', 'targetname', 'networktemplate', 'maxvms', 'maxvcpu', 'maxramgb', 'maxdiskgb', 'maxconcurrentruns', 'nodeaffinity', 'verifier', 'created'],
      tabs: [detailsTab, historyTab],
      actions: [
        { api: 'createRecoveryLab', icon: 'plus-outlined', label: 'label.recoverylabs.lab.create', listView: true, args: labArgs },
        { api: 'updateRecoveryLab', icon: 'edit-outlined', label: 'label.recoverylabs.lab.update', dataView: true, args: labArgs },
        { api: 'deleteRecoveryLab', icon: 'delete-outlined', label: 'label.recoverylabs.lab.delete', message: 'message.recoverylabs.lab.delete', dataView: true, popup: true }
      ]
    },
    {
      name: 'recoverylabsource',
      title: 'label.recoverylabs.sources',
      icon: 'database-outlined',
      docHelp: '',
      permission: ['listRecoveryLabSources'],
      columns: ['name', 'kind', 'url', 'readiness', 'lasttested'],
      details: ['name', 'id', 'kind', 'url', 'username', 'haspassword', 'pveextensionid', 'vspc', 'maxconcurrentrestores', 'ccsite', 'copymethod', 'copyrefreshed', 'readiness',
        'readinessdetail', 'lasttested', 'created'],
      tabs: [detailsTab, historyTab],
      actions: [
        { api: 'testRecoveryLabSource', icon: 'check-outlined', label: 'label.recoverylabs.source.test', message: 'message.recoverylabs.source.test', dataView: true, popup: true },
        { api: 'addRecoveryLabSource', icon: 'plus-outlined', label: 'label.recoverylabs.source.add', listView: true, args: sourceArgs, mapping: { kind: { options: ['vbr', 'cc_recovery'] } } },
        { api: 'updateRecoveryLabSource', icon: 'edit-outlined', label: 'label.recoverylabs.source.update', dataView: true, args: sourceArgs.filter(a => a !== 'kind') },
        { api: 'deleteRecoveryLabSource', icon: 'delete-outlined', label: 'label.recoverylabs.source.delete', message: 'message.recoverylabs.source.delete', dataView: true, popup: true }
      ]
    },
    { name: 'recoverylabtarget', title: 'label.recoverylabs.targets', icon: 'desktop-outlined', permission: ['listRecoveryLabTargets'], component: page('Targets') },
    { name: 'recoverylabsandbox', title: 'label.recoverylabs.sandbox', icon: 'safety-certificate-outlined', permission: ['listRecoveryLabVlans'], component: page('Sandbox') },
    { name: 'recoverylabworker', title: 'label.recoverylabs.workers', icon: 'camera-outlined', permission: ['listRecoveryLabWorkers'], component: page('Workers') },
    {
      name: 'recoverylaborphan',
      title: 'label.recoverylabs.orphans',
      icon: 'warning-outlined',
      docHelp: '',
      permission: ['listRecoveryLabOrphans'],
      columns: ['kind', 'extref', 'reason', 'age'],
      details: ['id', 'kind', 'extref', 'target', 'reason', 'allmarkers', 'age', 'runid'],
      actions: [
        { api: 'purgeRecoveryLabOrphan', icon: 'delete-outlined', label: 'label.recoverylabs.orphan.purge', message: 'message.recoverylabs.orphan.purge', dataView: true, popup: true }
      ]
    },
    {
      name: 'recoverylabcapacity',
      title: 'label.recoverylabs.capacity',
      icon: 'bar-chart-outlined',
      docHelp: '',
      permission: ['listRecoveryLabCapacity'],
      columns: ['targetname', 'kind', 'freerammb', 'runninglabrammb', 'failoverreserverammb', 'availablerammb', 'stagingfreegb', 'runsinprogress', 'queuedruns'],
      details: ['targetname', 'targetid', 'kind', 'freerammb', 'runninglabrammb', 'failoverreserverammb', 'availablerammb', 'stagingfreegb', 'runsinprogress',
        'maxconcurrentruns', 'queuedruns', 'detail']
    }
  ]
}
