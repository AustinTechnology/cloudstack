<!--
Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License.
-->
<template>
  <div>
    <a-alert
      v-if="!manage"
      type="info"
      show-icon
      style="margin-bottom: 12px"
      :message="$t('message.recoverylabs.schedule.readonly')" />
    <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
      <a-button v-if="manage" type="primary" @click="openCreate"><plus-outlined /> {{ $t('label.recoverylabs.schedule.create') }}</a-button>
      <a-button type="link" @click="load"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
      <span v-if="timezone" style="margin-left: auto; color: #888">{{ $t('message.recoverylabs.schedule.timezone', { zone: timezone }) }}</span>
    </div>
    <a-table
      size="small"
      :loading="loading"
      :columns="columns"
      :dataSource="schedules"
      :rowKey="(s) => s.id"
      :pagination="{ defaultPageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'cron'">
          <div>{{ cronText(record.cron, $t) }}</div>
          <a-tag v-if="cronText(record.cron, $t) !== record.cron" style="margin-top: 2px">{{ record.cron }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'state'">
          <a-tag :color="stateColor(record.state)">{{ record.state }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'nextfireshown'">{{ record.nextfireshown || '-' }}</template>
        <template v-else-if="column.dataIndex === 'lastfireshown'">
          {{ record.lastfireshown || '-' }}
          <a-tag v-if="record.lastrunresult" :color="resultColor(record.lastrunresult)">{{ record.lastrunresult }}</a-tag>
          <a-tag v-else-if="record.lastrunstatus">{{ record.lastrunstatus }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'nocapacityskips'">
          <a-tag v-if="record.nocapacityskips > 0" :color="record.nocapacityskips >= 3 ? 'red' : 'orange'">{{ record.nocapacityskips }}</a-tag>
        </template>
        <template v-else-if="column.key === 'actions'">
          <span v-if="manage">
            <a-button size="small" type="link" @click="toggle(record)">
              {{ record.state === 'Active' ? $t('label.recoverylabs.schedule.pause') : $t('label.recoverylabs.schedule.resume') }}
            </a-button>
            <a-button size="small" type="link" @click="openEdit(record)">{{ $t('label.edit') }}</a-button>
            <a-popconfirm :title="$t('message.recoverylabs.schedule.delete')" @confirm="remove(record)">
              <a-button size="small" type="link" danger>{{ $t('label.delete') }}</a-button>
            </a-popconfirm>
          </span>
        </template>
      </template>
    </a-table>

    <a-modal
      :visible="formVisible"
      :title="form.id ? $t('label.recoverylabs.schedule.edit') : $t('label.recoverylabs.schedule.create')"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: !!problem }"
      @ok="save"
      @cancel="formVisible = false">
      <a-form layout="vertical">
        <a-form-item v-if="!form.id && !job" :label="$t('label.recoverylabs.schedule.job')" required>
          <a-select
            v-model:value="form.jobid"
            show-search
            option-filter-prop="label"
            :options="jobOptions"
            :loading="loadingJobs" />
        </a-form-item>
        <a-form-item
          :label="$t('label.recoverylabs.schedule.cron')"
          :validate-status="form.cron && problem === 'fields' ? 'error' : ''"
          :help="form.cron && problem === 'fields' ? $t('message.recoverylabs.schedule.cron.fields') : cronHelp"
          required>
          <a-input v-model:value="form.cron" placeholder="0 2 * * *" style="font-family: monospace" />
          <div style="margin-top: 6px">
            <a-tag v-for="p in presets" :key="p.key" style="cursor: pointer" @click="form.cron = p.cron">{{ $t('label.recoverylabs.schedule.preset.' + p.key) }}</a-tag>
          </div>
        </a-form-item>
        <a-form-item
          :label="$t('label.recoverylabs.schedule.window')"
          :validate-status="problem === 'window' ? 'error' : ''"
          :help="$t('message.recoverylabs.schedule.window.help')">
          <a-input-number v-model:value="form.windowendminutes" :min="5" :max="1440" />
        </a-form-item>
        <a-form-item :label="$t('label.state')">
          <a-radio-group v-model:value="form.state">
            <a-radio-button value="Active">{{ $t('label.recoverylabs.schedule.active') }}</a-radio-button>
            <a-radio-button value="Paused">{{ $t('label.recoverylabs.schedule.paused') }}</a-radio-button>
          </a-radio-group>
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { PRESETS, canManage, cronProblem, cronText, errorText, formProblem, resultColor, scheduleRequest, stateColor } from './util'

const BLANK = { id: '', jobid: undefined, cron: '', windowendminutes: 120, state: 'Active' }

// The schedules of every job the caller may see (the Schedules page), or of one job (its Schedules tab, when `job` is given). Create, pause, edit and delete are offered
// when the caller has the create API; the server decides again (a Domain Admin needs the domain's recoverylabs.customer.schedule.enabled).
export default {
  name: 'RecoveryLabsScheduleTable',
  props: {
    job: {
      type: Object,
      default: null
    }
  },
  data () {
    return {
      schedules: [],
      loading: false,
      saving: false,
      formVisible: false,
      form: { ...BLANK },
      jobs: [],
      loadingJobs: false,
      presets: PRESETS
    }
  },
  computed: {
    manage () {
      return canManage(this.$store.getters.apis)
    },
    timezone () {
      const s = this.schedules.find(x => x.timezone)
      return s ? s.timezone : ''
    },
    problem () {
      return formProblem(this.form, !this.form.id)
    },
    cronHelp () {
      return this.form.cron && !cronProblem(this.form.cron) ? cronText(this.form.cron, this.$t) : this.$t('message.recoverylabs.schedule.cron.help')
    },
    jobOptions () {
      return this.jobs.map(j => ({ value: j.id, label: j.name + (j.domain ? ' (' + j.domain + ')' : '') }))
    },
    columns () {
      const cols = []
      if (!this.job) {
        cols.push({ title: this.$t('label.recoverylabs.schedule.job'), dataIndex: 'verificationjobname' })
        cols.push({ title: this.$t('label.domain'), dataIndex: 'domain' })
      }
      cols.push({ title: this.$t('label.recoverylabs.schedule.cron'), dataIndex: 'cron' })
      cols.push({ title: this.$t('label.recoverylabs.schedule.window'), dataIndex: 'windowendminutes', width: 110 })
      cols.push({ title: this.$t('label.state'), dataIndex: 'state', width: 100 })
      cols.push({ title: this.$t('label.recoverylabs.schedule.next'), dataIndex: 'nextfireshown', width: 190 })
      cols.push({ title: this.$t('label.recoverylabs.schedule.last'), dataIndex: 'lastfireshown', width: 280 })
      cols.push({ title: this.$t('label.recoverylabs.schedule.skips'), dataIndex: 'nocapacityskips', width: 90 })
      cols.push({ title: '', key: 'actions', width: 220 })
      return cols
    }
  },
  watch: {
    'job.id' () {
      this.load()
    }
  },
  created () {
    this.load()
  },
  methods: {
    cronText,
    stateColor,
    resultColor,
    load () {
      this.loading = true
      const params = this.job ? { verificationjobid: this.job.id } : {}
      getAPI('listRecoveryLabSchedules', params).then(json => {
        this.schedules = json.listrecoverylabschedulesresponse.recoverylabschedule || []
      }).catch(e => { this.schedules = []; this.$message.error(errorText(e)) }).finally(() => { this.loading = false })
    },
    loadJobs () {
      this.loadingJobs = true
      getAPI('listRecoveryLabJobs', { pagesize: 500 }).then(json => {
        this.jobs = json.listrecoverylabjobsresponse.recoverylabjob || []
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.loadingJobs = false })
    },
    openCreate () {
      this.form = { ...BLANK, jobid: this.job ? this.job.id : undefined }
      if (!this.job && this.jobs.length === 0) {
        this.loadJobs()
      }
      this.formVisible = true
    },
    openEdit (s) {
      this.form = { id: s.id, jobid: s.verificationjobid, cron: s.cron, windowendminutes: s.windowendminutes, state: s.state }
      this.formVisible = true
    },
    save () {
      if (this.problem) {
        return
      }
      const isNew = !this.form.id
      this.saving = true
      postAPI(isNew ? 'createRecoveryLabSchedule' : 'updateRecoveryLabSchedule', scheduleRequest(this.form, isNew)).then(() => {
        this.$message.success(this.$t(isNew ? 'message.recoverylabs.schedule.created' : 'message.recoverylabs.schedule.updated'))
        this.formVisible = false
        this.load()
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.saving = false })
    },
    toggle (s) {
      const pause = s.state === 'Active'
      postAPI('updateRecoveryLabSchedule', { id: s.id, state: pause ? 'Paused' : 'Active' }).then(() => {
        this.$message.success(this.$t(pause ? 'message.recoverylabs.schedule.paused' : 'message.recoverylabs.schedule.resumed'))
        this.load()
      }).catch(e => { this.$message.error(errorText(e)); this.load() })
    },
    remove (s) {
      postAPI('deleteRecoveryLabSchedule', { id: s.id }).then(() => {
        this.$message.success(this.$t('message.recoverylabs.schedule.deleted'))
        this.load()
      }).catch(e => { this.$message.error(errorText(e)); this.load() })
    }
  }
}
</script>
