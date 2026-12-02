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
  <a-table
    size="small"
    :loading="busy"
    :columns="columns"
    :dataSource="vms"
    :rowKey="(v) => v.id"
    :pagination="false">
    <template #bodyCell="{ column, record }">
      <template v-if="column.dataIndex === 'state'">
        <a-tag :color="color(record.state)">{{ record.state }}</a-tag>
      </template>
      <template v-if="column.dataIndex === 'restorepointtime'">
        {{ record.restorepointtime ? $toLocaleDate(record.restorepointtime) : '' }}
        <span v-if="record.rpoageseconds != null"> ({{ Math.round(record.rpoageseconds / 3600) }} h)</span>
      </template>
      <template v-if="column.dataIndex === 'required'">{{ record.required ? $t('label.yes') : $t('label.no') }}</template>
      <template v-if="column.dataIndex === 'detail'">
        <div v-if="record.error" style="color: #cf1322">{{ record.error }}</div>
        <div v-if="record.warnings" style="color: #d48806">{{ record.warnings }}</div>
      </template>
    </template>
  </a-table>
</template>

<script>
import { getAPI } from '@/api'

const COLORS = { HEALTHY: 'green', UNHEALTHY: 'red', TIMED_OUT: 'red', SKIPPED: 'orange', BOOTING: 'blue', RESTORING: 'blue', RESTORED: 'blue', ISOLATED: 'blue' }

export default {
  name: 'RecoveryLabsRunVmsTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      vms: [],
      busy: false,
      timer: null,
      columns: [
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.recoverylabs.bootgroup'), dataIndex: 'bootgroup', width: 100 },
        { title: this.$t('label.recoverylabs.required'), dataIndex: 'required', width: 90 },
        { title: this.$t('label.state'), dataIndex: 'state', width: 130 },
        { title: this.$t('label.recoverylabs.restorepoint'), dataIndex: 'restorepointtime', width: 230 },
        { title: this.$t('label.recoverylabs.bootseconds'), dataIndex: 'bootseconds', width: 110 },
        { title: this.$t('label.details'), dataIndex: 'detail' }
      ]
    }
  },
  watch: {
    'resource.id' () {
      this.fetch()
    }
  },
  created () {
    this.fetch()
    // Re-list every 15 s while the run is in progress (DESIGN 12.2)
    this.timer = setInterval(() => {
      if (this.resource.status === 'In Progress') {
        this.fetch(true)
      }
    }, 15000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    color (state) {
      return COLORS[state] || 'default'
    },
    fetch (quiet) {
      this.busy = quiet !== true
      getAPI('listRecoveryLabRunVms', { runid: this.resource.id }).then(json => {
        this.vms = json.listrecoverylabrunvmsresponse.recoverylabrunvm || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    }
  }
}
</script>
