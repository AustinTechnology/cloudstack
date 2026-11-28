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
      <a-select v-model:value="state" style="min-width: 160px" allow-clear :placeholder="$t('label.state')" @change="fetch">
        <a-select-option v-for="s in states" :key="s" :value="s">{{ s }}</a-select-option>
      </a-select>
      <a-input v-model:value="search" style="max-width: 240px" allow-clear :placeholder="$t('label.search')" />
      <a-button type="link" @click="fetch"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
      <a-button type="link" @click="exportCsv"><download-outlined /> CSV</a-button>
    </div>
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="filtered"
      rowKey="id"
      :pagination="{ defaultPageSize: 25 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'state'"><a-tag :color="color(record.state)">{{ record.state }}</a-tag></template>
        <template v-if="column.dataIndex === 'haloclientname'">{{ record.haloclientname || record.haloclientid }}</template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'BillingRunLinesTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      lines: [],
      state: undefined,
      search: '',
      busy: false,
      states: ['planned', 'no_change', 'conflict', 'unclaimed', 'missing_line', 'late', 'dry_run', 'applied', 'rejected', 'unknown', 'manual'],
      columns: [
        { title: this.$t('label.halopsa.billing.client'), dataIndex: 'haloclientname' },
        { title: this.$t('label.halopsa.billing.sku'), dataIndex: 'skuname' },
        { title: this.$t('label.type'), dataIndex: 'linekind', width: 100 },
        { title: this.$t('label.halopsa.billing.current'), dataIndex: 'haloqty', width: 90 },
        { title: this.$t('label.halopsa.billing.proposed'), dataIndex: 'proposedqty', width: 90 },
        { title: this.$t('label.halopsa.billing.difference'), dataIndex: 'difference', width: 90 },
        { title: this.$t('label.halopsa.billing.value'), dataIndex: 'estimatedvalue', width: 90 },
        { title: this.$t('label.state'), dataIndex: 'state', width: 120 },
        { title: this.$t('label.description'), dataIndex: 'note' }
      ]
    }
  },
  computed: {
    filtered () {
      const q = this.search.trim().toLowerCase()
      return q ? this.lines.filter(l => JSON.stringify(l).toLowerCase().includes(q)) : this.lines
    }
  },
  watch: {
    'resource.id' () {
      this.fetch()
    }
  },
  created () {
    this.fetch()
  },
  methods: {
    fetch () {
      this.busy = true
      const params = { runid: this.resource.id }
      if (this.state) {
        params.state = this.state
      }
      getAPI('listHaloBillingLines', params).then(json => {
        this.lines = json.listhalobillinglinesresponse.halobillingline || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    color (s) {
      return { planned: 'blue', applied: 'green', conflict: 'red', rejected: 'red', unknown: 'red', late: 'orange', missing_line: 'orange', unclaimed: 'orange' }[s]
    },
    exportCsv () {
      const cols = ['haloclientid', 'haloclientname', 'skuname', 'linekind', 'halorecurringinvoiceid', 'halolineid', 'haloqty', 'proposedqty', 'difference', 'unitprice', 'estimatedvalue', 'state', 'note']
      const esc = v => '"' + String(v === undefined ? '' : v).replace(/"/g, '""') + '"'
      const rows = [cols.join(',')].concat(this.filtered.map(l => cols.map(c => esc(l[c])).join(',')))
      const a = document.createElement('a')
      a.href = URL.createObjectURL(new Blob([rows.join('\n')], { type: 'text/csv' }))
      a.download = 'halo-billing-' + this.resource.period + '.csv'
      a.click()
    }
  }
}
</script>
