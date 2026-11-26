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
    <div style="display: flex; gap: 12px; margin-bottom: 12px">
      <a-select v-model:value="type" style="min-width: 180px" allow-clear :placeholder="$t('label.type')">
        <a-select-option v-for="t in types" :key="t" :value="t">{{ t }}</a-select-option>
      </a-select>
      <a-button type="link" @click="fetch"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="filtered"
      :rowKey="(e, i) => e.timestamp + i"
      :pagination="{ defaultPageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'timestamp'">{{ $toLocaleDate(record.timestamp) }}</template>
        <template v-if="column.dataIndex === 'type'"><a-tag :color="colour(record)">{{ record.type }}</a-tag></template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'SiteConnectionHistoryTab',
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
      events: [],
      type: undefined,
      busy: false,
      columns: [
        { title: this.$t('label.date'), dataIndex: 'timestamp', width: 190 },
        { title: this.$t('label.type'), dataIndex: 'type', width: 130 },
        { title: this.$t('label.description'), dataIndex: 'description' },
        { title: this.$t('label.username'), dataIndex: 'username', width: 220 }
      ]
    }
  },
  computed: {
    types () {
      return [...new Set(this.events.map(e => e.type))].sort()
    },
    filtered () {
      return this.type ? this.events.filter(e => e.type === this.type) : this.events
    }
  },
  created () {
    this.fetch()
  },
  methods: {
    fetch () {
      this.busy = true
      getAPI('listSiteConnectionEvents', { siteconnectionid: this.resource.id }).then(json => {
        this.events = json.listsiteconnectioneventsresponse.siteconnectionevent || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    colour (e) {
      if (e.type === 'State') {
        return / to (Down|Issue)/.test(e.description) ? 'red' : / to Connected/.test(e.description) ? 'green' : 'blue'
      }
      return { Plan: 'purple', Cancellation: 'red', Maintenance: 'orange', Notification: 'gold', Diagnostic: 'cyan', Carrier: 'geekblue' }[e.type] || 'default'
    }
  }
}
</script>
