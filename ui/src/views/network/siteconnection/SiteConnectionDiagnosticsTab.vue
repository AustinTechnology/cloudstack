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

<template>
  <div>
    <a-spin :spinning="loadingActions">
      <a-alert
        v-if="actionsError"
        type="warning"
        show-icon
        :message="actionsError"
        style="margin-bottom: 12px" />
      <div v-if="!actionsError && actions.length === 0 && !loadingActions" style="margin-bottom: 12px">
        {{ $t('message.siteconnection.no.actions') }}
      </div>
      <div style="display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px">
        <template v-for="action in actions" :key="action.id">
          <a-popconfirm
            v-if="action.disruptive"
            :title="$t('message.siteconnection.confirm.disruptive', { action: action.name, name: resource.name })"
            :okText="$t('label.yes')"
            :cancelText="$t('label.no')"
            @confirm="run(action)">
            <a-tooltip :title="action.description">
              <a-button danger :loading="running === action.id" :disabled="!!running">
                <thunderbolt-outlined /> {{ action.name }}
              </a-button>
            </a-tooltip>
          </a-popconfirm>
          <a-tooltip v-else :title="action.description">
            <a-button :loading="running === action.id" :disabled="!!running" @click="run(action)">
              <api-outlined /> {{ action.name }}
            </a-button>
          </a-tooltip>
        </template>
        <a-button v-if="actions.length" type="link" @click="fetchAll">
          <reload-outlined /> {{ $t('label.refresh') }}
        </a-button>
      </div>
    </a-spin>

    <a-table
      size="small"
      :loading="loadingJobs"
      :columns="columns"
      :dataSource="jobs"
      :rowKey="item => item.id"
      :pagination="{ defaultPageSize: 10 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'state'">
          <a-tag :color="stateColor(record.state)">{{ record.state }}</a-tag>
        </template>
        <template v-if="column.dataIndex === 'created'">
          {{ $toLocaleDate(record.created) }}
        </template>
      </template>
      <template #expandedRowRender="{ record }">
        <pre style="white-space: pre-wrap; margin: 0">{{ pretty(record.output) }}</pre>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'

export default {
  name: 'SiteConnectionDiagnosticsTab',
  props: {
    resource: {
      type: Object,
      required: true
    },
    loading: {
      type: Boolean,
      default: false
    }
  },
  data () {
    return {
      actions: [],
      actionsError: null,
      jobs: [],
      loadingActions: false,
      loadingJobs: false,
      running: null,
      refreshTimer: null,
      columns: [
        { title: this.$t('label.action'), dataIndex: 'actionname' },
        { title: this.$t('label.state'), dataIndex: 'state' },
        { title: this.$t('label.result'), dataIndex: 'result' },
        { title: this.$t('label.username'), dataIndex: 'username' },
        { title: this.$t('label.created'), dataIndex: 'created' }
      ]
    }
  },
  created () {
    this.fetchAll()
  },
  beforeUnmount () {
    clearTimeout(this.refreshTimer)
  },
  watch: {
    resource: {
      deep: true,
      handler (newItem, oldItem) {
        if (newItem && (!oldItem || newItem.id !== oldItem.id)) {
          this.fetchAll()
        }
      }
    }
  },
  methods: {
    fetchAll () {
      this.fetchActions()
      this.fetchJobs()
    },
    fetchActions () {
      this.loadingActions = true
      this.actionsError = null
      getAPI('listSiteConnectionActions', { id: this.resource.id }).then(json => {
        this.actions = json.listsiteconnectionactionsresponse.siteconnectionaction || []
      }).catch(error => {
        this.actions = []
        this.actionsError = error.response?.headers?.['x-description'] || error.message
      }).finally(() => {
        this.loadingActions = false
      })
    },
    fetchJobs () {
      this.loadingJobs = true
      getAPI('listSiteConnectionJobs', { siteconnectionid: this.resource.id }).then(json => {
        this.jobs = json.listsiteconnectionjobsresponse.siteconnectionjob || []
        clearTimeout(this.refreshTimer)
        if (this.jobs.some(j => j.state === 'Running' || j.state === 'TimedOut')) {
          // the carrier is still working on a queued test; listing reads it again
          this.refreshTimer = setTimeout(() => this.fetchJobs(), 15000)
        }
      }).catch(error => {
        this.$notifyError(error)
      }).finally(() => {
        this.loadingJobs = false
      })
    },
    run (action) {
      const api = action.disruptive ? 'resetSiteConnection' : 'runSiteConnectionTest'
      this.running = action.id
      postAPI(api, { id: this.resource.id, action: action.id }).then(response => {
        this.fetchJobs()
        this.$pollJob({
          jobId: response[api.toLowerCase() + 'response'].jobid,
          title: action.name,
          description: this.resource.name,
          successMethod: (result) => {
            const job = result.jobresult.siteconnectionjob
            this.$message.info(`${action.name}: ${job.state}${job.result ? ' - ' + job.result : ''}`)
            this.running = null
            this.fetchJobs()
          },
          errorMethod: () => {
            this.running = null
            this.fetchJobs()
          },
          loadingMessage: `${action.name}...`,
          catchMessage: this.$t('error.fetching.async.job.result'),
          catchMethod: () => {
            this.running = null
            this.fetchJobs()
          }
        })
      }).catch(error => {
        this.$notifyError(error)
        this.running = null
      })
    },
    stateColor (state) {
      return { Completed: 'green', Running: 'blue', Failed: 'red', TimedOut: 'orange' }[state] || 'default'
    },
    pretty (output) {
      if (!output) {
        return ''
      }
      try {
        return JSON.stringify(JSON.parse(output), null, 2)
      } catch (e) {
        return output
      }
    }
  }
}
</script>
