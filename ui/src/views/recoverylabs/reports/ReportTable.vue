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
    :loading="loading"
    :columns="columns"
    :dataSource="reports"
    :rowKey="(r) => r.id"
    :pagination="{ defaultPageSize: 20, hideOnSinglePage: true }">
    <template #bodyCell="{ column, record }">
      <template v-if="column.dataIndex === 'generated'">
        <a-tooltip :title="record.id">{{ record.generated ? $toLocaleDate(record.generated) : '' }}</a-tooltip>
      </template>
      <template v-else-if="column.dataIndex === 'kind'">
        <a-tag>{{ $t(kindKey(record.kind)) }}</a-tag>
      </template>
      <template v-else-if="column.dataIndex === 'customer'">{{ customerOf(record) }}</template>
      <template v-else-if="column.dataIndex === 'subject'">{{ subjectOf(record) }}</template>
      <template v-else-if="column.dataIndex === 'result'">
        <a-tag v-if="record.result" :color="resultColor(record.result)">{{ record.result }}</a-tag>
      </template>
      <template v-else-if="column.dataIndex === 'halo'">
        <a-tooltip :title="record.halonotedetail">
          <a-tag :color="haloColor(record.halonotestate)">{{ $t(haloKey(record.halonotestate)) }}</a-tag>
        </a-tooltip>
      </template>
      <template v-else-if="column.key === 'actions'">
        <a-button size="small" type="link" @click="$emit('view', record)"><eye-outlined /> {{ $t('label.recoverylabs.reports.view') }}</a-button>
        <a-button size="small" type="link" @click="$emit('print', record)"><printer-outlined /> {{ $t('label.recoverylabs.reports.print') }}</a-button>
        <a-popconfirm v-if="admin" :title="$t('message.recoverylabs.reports.halo.confirm')" @confirm="$emit('send', record)">
          <a-button size="small" type="link"><send-outlined /> {{ $t('label.recoverylabs.reports.halo.send') }}</a-button>
        </a-popconfirm>
      </template>
    </template>
    <template #expandedRowRender="{ record }">
      <div style="font-size: 12px">
        <div>{{ record.summary }}</div>
        <div style="color: #999">SHA-256 {{ record.sha256 }} · {{ record.storage }}</div>
        <div v-if="admin && record.halonotetext" style="margin-top: 6px">
          <b>{{ $t('label.recoverylabs.reports.halo') }}:</b> {{ record.halonotedetail }}
          <pre class="note">{{ record.halonotetext }}</pre>
        </div>
      </div>
    </template>
    <template #emptyText>{{ $t('message.recoverylabs.reports.empty') }}</template>
  </a-table>
</template>

<script>
import { PrinterOutlined, SendOutlined } from '@ant-design/icons-vue'
import { customerOf, haloColor, haloKey, kindKey, resultColor, subjectOf } from './util'

export default {
  name: 'RecoveryLabsReportTable',
  components: { PrinterOutlined, SendOutlined },
  props: {
    reports: { type: Array, default: () => [] },
    loading: { type: Boolean, default: false },
    admin: { type: Boolean, default: false },
    showCustomer: { type: Boolean, default: true }
  },
  emits: ['view', 'print', 'send'],
  computed: {
    columns () {
      const cols = [
        { title: this.$t('label.recoverylabs.reports.generated'), dataIndex: 'generated', width: 190, defaultSortOrder: 'descend', sorter: (a, b) => new Date(a.generated) - new Date(b.generated) },
        { title: this.$t('label.recoverylabs.reports.kind'), dataIndex: 'kind', width: 100 }
      ]
      if (this.showCustomer) {
        cols.push({ title: this.$t('label.recoverylabs.reports.customer'), dataIndex: 'customer' })
      }
      cols.push({ title: this.$t('label.recoverylabs.reports.subject'), dataIndex: 'subject' })
      cols.push({ title: this.$t('label.result'), dataIndex: 'result', width: 160 })
      if (this.admin) {
        cols.push({ title: this.$t('label.recoverylabs.reports.halo'), dataIndex: 'halo', width: 120 })
      }
      cols.push({ title: '', key: 'actions', width: this.admin ? 330 : 190 })
      return cols
    }
  },
  methods: { customerOf, haloColor, haloKey, kindKey, resultColor, subjectOf }
}
</script>

<style scoped>
.note {
  margin: 4px 0 0;
  white-space: pre-wrap;
  font-size: 12px;
}
</style>
