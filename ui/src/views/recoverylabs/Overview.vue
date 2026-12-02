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
      v-if="truncated"
      type="warning"
      show-icon
      style="margin-bottom: 12px"
      :message="$t('message.recoverylabs.overview.truncated')" />
    <a-card :bordered="false" style="margin-bottom: 16px">
      <div style="display: flex; gap: 40px; flex-wrap: wrap; align-items: flex-end">
        <a-statistic :title="$t('label.recoverylabs.overview.runs')" :value="summary.total" />
        <a-statistic :title="$t('label.recoverylabs.overview.verified')" :value="summary.percent === null ? '-' : summary.percent + ' %'" />
        <a-statistic :title="$t('label.recoverylabs.overview.failed')" :value="summary.failed" :value-style="summary.failed ? { color: '#cf1322' } : {}" />
        <a-statistic :title="$t('label.recoverylabs.overview.running')" :value="summary.running.length" />
        <a-statistic :title="$t('label.recoverylabs.overview.queued')" :value="summary.queued.length" />
        <a-button type="link" :loading="loading" @click="load"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
      </div>
    </a-card>

    <a-card :bordered="false" :title="$t('label.recoverylabs.overview.perday')" style="margin-bottom: 16px">
      <table style="width: 100%; border-collapse: collapse">
        <tr v-for="d in summary.days" :key="d.day">
          <td style="width: 110px; padding: 3px 0">{{ d.day }}</td>
          <td style="width: 40px; text-align: right; padding-right: 8px">{{ d.total }}</td>
          <td>
            <div style="display: flex; height: 14px; background: #f5f5f5">
              <div
                v-for="seg in segments"
                :key="seg.key"
                :title="seg.key + ': ' + d[seg.key]"
                :style="{ width: width(d[seg.key]) + '%', background: seg.colour }" />
            </div>
          </td>
        </tr>
      </table>
      <div style="margin-top: 8px">
        <a-tag v-for="seg in segments" :key="seg.key" :color="seg.colour">{{ seg.key }}</a-tag>
      </div>
    </a-card>

    <a-card :bordered="false" :title="$t('label.recoverylabs.overview.percustomer')" style="margin-bottom: 16px">
      <a-table size="small" :columns="customerColumns" :dataSource="summary.customers" :rowKey="(c) => c.domain" :pagination="false">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'percent'">
            <a-tag :color="percentColor(record.percent)">{{ record.percent === null ? '-' : record.percent + ' %' }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'lastresult'">{{ record.lastresult || '' }}</template>
        </template>
      </a-table>
    </a-card>

    <a-card :bordered="false" :title="$t('label.recoverylabs.overview.runningnow')" style="margin-bottom: 16px">
      <a-table size="small" :columns="runningColumns" :dataSource="running" :rowKey="(r) => r.id" :pagination="false">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'started'">{{ record.started ? $toLocaleDate(record.started) : $toLocaleDate(record.queued) }}</template>
          <template v-else-if="column.dataIndex === 'phase'">
            <a-tag :color="record.phase === 'QUEUED' ? 'default' : 'blue'">{{ record.phase }}</a-tag>
            <span v-if="record.queuereason" style="color: #888">{{ record.queuereason }}</span>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-card v-if="showCapacity" :bordered="false" :title="$t('label.recoverylabs.capacity')" style="margin-bottom: 16px">
      <a-table size="small" :columns="capacityColumns" :dataSource="capacity" :rowKey="(c) => c.targetid" :pagination="false" />
    </a-card>

    <a-card v-if="showAlerts" :bordered="false" :title="$t('label.recoverylabs.overview.alerts')">
      <a-table size="small" :columns="alertColumns" :dataSource="alerts" :rowKey="(a) => a.id" :pagination="false">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'sent'">{{ $toLocaleDate(record.sent) }}</template>
        </template>
      </a-table>
    </a-card>
  </div>
</template>

<script>
import { getAPI } from '@/api'
import { barWidth, percentColor, summarise } from './overview/stats'

const ZONE = 'Australia/Perth'
const RUN_LIMIT = 1000
const ALERT_TYPE_RECOVERY_LABS = 125

// The dashboard (DESIGN 12.2): the last 7 days of runs, the verified percentage per customer, what runs now, capacity and the plugin's alerts. A customer sees their own domain's
// runs (the list API scopes them); capacity and alerts are admin APIs and are shown only to a caller who has them.
export default {
  name: 'RecoveryLabsOverview',
  data () {
    return {
      runs: [],
      capacity: [],
      alerts: [],
      loading: false,
      truncated: false,
      timer: null,
      now: new Date(),
      segments: [
        { key: 'Verified', colour: '#52c41a' },
        { key: 'Verified with warnings', colour: '#faad14' },
        { key: 'Not verified', colour: '#f5222d' },
        { key: 'Error', colour: '#a8071a' },
        { key: 'Cancelled', colour: '#bfbfbf' },
        { key: 'inprogress', colour: '#1890ff' }
      ],
      customerColumns: [
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.recoverylabs.runs'), dataIndex: 'runs', width: 90 },
        { title: this.$t('label.recoverylabs.overview.verifiedruns'), dataIndex: 'verified', width: 110 },
        { title: this.$t('label.recoverylabs.overview.failedruns'), dataIndex: 'failed', width: 110 },
        { title: this.$t('label.recoverylabs.overview.verified'), dataIndex: 'percent', width: 120 },
        { title: this.$t('label.recoverylabs.overview.lastresult'), dataIndex: 'lastresult' }
      ],
      runningColumns: [
        { title: this.$t('label.recoverylabs.schedule.job'), dataIndex: 'verificationjobname' },
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.recoverylabs.overview.trigger'), dataIndex: 'trigger', width: 100 },
        { title: this.$t('label.recoverylabs.overview.phase'), dataIndex: 'phase' },
        { title: this.$t('label.recoverylabs.overview.since'), dataIndex: 'started', width: 200 }
      ],
      capacityColumns: [
        { title: this.$t('label.recoverylabs.targets'), dataIndex: 'targetname' },
        { title: this.$t('label.recoverylabs.overview.availableram'), dataIndex: 'availablerammb', width: 150 },
        { title: this.$t('label.recoverylabs.overview.runninglabram'), dataIndex: 'runninglabrammb', width: 150 },
        { title: this.$t('label.recoverylabs.overview.runsinprogress'), dataIndex: 'runsinprogress', width: 120 },
        { title: this.$t('label.recoverylabs.overview.queuedruns'), dataIndex: 'queuedruns', width: 120 }
      ],
      alertColumns: [
        { title: this.$t('label.date'), dataIndex: 'sent', width: 200 },
        { title: this.$t('label.description'), dataIndex: 'description' }
      ]
    }
  },
  computed: {
    summary () {
      return summarise(this.runs, this.now, ZONE)
    },
    running () {
      return this.summary.running.concat(this.summary.queued)
    },
    maxDay () {
      return Math.max(0, ...this.summary.days.map(d => d.total))
    },
    showCapacity () {
      return !!(this.$store.getters.apis && this.$store.getters.apis.listRecoveryLabCapacity)
    },
    showAlerts () {
      return !!(this.$store.getters.apis && this.$store.getters.apis.listAlerts)
    }
  },
  created () {
    this.load()
    this.timer = setInterval(this.load, 30000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    percentColor,
    width (n) {
      return barWidth(n, this.maxDay)
    },
    load () {
      this.loading = true
      this.now = new Date()
      const jobs = [getAPI('listRecoveryLabRuns', { pagesize: RUN_LIMIT }).then(json => {
        this.runs = json.listrecoverylabrunsresponse.recoverylabrun || []
        this.truncated = this.runs.length >= RUN_LIMIT
      }).catch(() => { this.runs = [] })]
      if (this.showCapacity) {
        jobs.push(getAPI('listRecoveryLabCapacity', {}).then(json => {
          this.capacity = json.listrecoverylabcapacityresponse.recoverylabcapacity || []
        }).catch(() => { this.capacity = [] }))
      }
      if (this.showAlerts) {
        jobs.push(getAPI('listAlerts', { type: ALERT_TYPE_RECOVERY_LABS, pagesize: 10 }).then(json => {
          this.alerts = json.listalertsresponse.alert || []
        }).catch(() => { this.alerts = [] }))
      }
      Promise.all(jobs).finally(() => { this.loading = false })
    }
  }
}
</script>
