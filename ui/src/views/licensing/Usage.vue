<!-- Licensed to the Apache Software Foundation (ASF) under one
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
  <div class="spla-usage">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.usage') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-radio-group v-model:value="mode" button-style="solid" @change="load">
          <a-radio-button value="daily">{{ $t('label.spla.daily') }}</a-radio-button>
          <a-radio-button value="period">{{ $t('label.spla.period') }}</a-radio-button>
        </a-radio-group>
        <template v-if="mode === 'daily'">
          <a-input v-model:value="start" type="date" style="width: 160px" />
          <a-input v-model:value="end" type="date" style="width: 160px" />
        </template>
        <template v-else>
          <a-input v-model:value="month" type="month" style="width: 160px" />
          <a-select v-if="admin" v-model:value="basis" style="width: 120px" :options="[{ value: 'report' }, { value: 'bill' }]" />
        </template>
        <a-select v-if="admin" v-model:value="domainid" allow-clear show-search option-filter-prop="label" :placeholder="$t('label.domain')" style="width: 220px" :options="domains" />
        <a-input v-model:value="productkey" allow-clear :placeholder="$t('label.spla.key')" style="width: 170px" />
        <a-button type="primary" :loading="loading" @click="load">{{ $t('label.spla.load') }}</a-button>
        <span class="spacer" />
        <a-button v-if="canRefresh" :loading="refreshing" @click="refresh"><sync-outlined /> {{ $t('label.spla.refresh') }}</a-button>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-alert v-if="note" type="success" show-icon :message="note" style="margin-bottom: 12px" />
      <a-table size="small" row-key="rk" :loading="loading" :columns="columns" :data-source="rows" :pagination="{ pageSize: 25, showSizeChanger: false }" :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'productkey'">
            <strong>{{ text }}</strong>
            <a-tooltip v-if="record.productname" :title="record.productname"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="['quantity', 'reportqty', 'billqty'].includes(column.dataIndex)">{{ fmt(text) }}</template>
          <template v-else-if="column.dataIndex === 'exceptions'">
            <a-tag v-for="e in codes(text)" :key="e" color="orange">{{ e }}</a-tag>
          </template>
        </template>
      </a-table>
    </a-card>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText, num, today, daysAgo } from './util'

export default {
  name: 'SplaUsage',
  data () {
    return {
      mode: 'daily',
      start: daysAgo(30),
      end: today(),
      month: today().slice(0, 7),
      basis: 'report',
      domainid: undefined,
      productkey: '',
      domains: [],
      rows: [],
      loading: false,
      refreshing: false,
      error: '',
      note: ''
    }
  },
  computed: {
    admin () {
      return this.$store.getters.userInfo.roletype === 'Admin'
    },
    canRefresh () {
      return 'refreshSplaUsage' in this.$store.getters.apis
    },
    columns () {
      const cols = [
        { title: this.mode === 'daily' ? this.$t('label.spla.day') : this.$t('label.spla.period'), dataIndex: this.mode === 'daily' ? 'day' : 'period' },
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'quantity', align: 'right' }
      ]
      if (this.mode === 'daily') {
        cols.push({ title: this.$t('label.spla.report'), dataIndex: 'reportqty', align: 'right' })
        if (this.admin) cols.push({ title: this.$t('label.spla.bill'), dataIndex: 'billqty', align: 'right' })
        cols.push({ title: this.$t('label.spla.units'), dataIndex: 'units', align: 'right' })
      } else {
        cols.push({ title: this.$t('label.spla.basis'), dataIndex: 'basis' }, { title: this.$t('label.spla.units'), dataIndex: 'units', align: 'right' })
      }
      cols.push({ title: this.$t('label.spla.exceptions'), dataIndex: 'exceptions' })
      return cols
    }
  },
  created () {
    this.load()
    if (this.admin) {
      callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
        this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
      })
    }
  },
  methods: {
    fmt: num,
    codes (text) {
      if (!text) return []
      try {
        const o = JSON.parse(text)
        return Array.isArray(o) ? o.map(e => e.code) : Object.keys(o).map(k => k + ' ×' + o[k])
      } catch (e) {
        return String(text).split(',')
      }
    },
    load () {
      this.loading = true
      this.error = ''
      const p = {}
      if (this.domainid) p.domainid = this.domainid
      if (this.productkey) p.productkey = this.productkey
      if (this.mode === 'daily') {
        p.startdate = this.start
        p.enddate = this.end
      } else {
        p.period = 'halo:' + this.month
        p.basis = this.basis
      }
      callAPI('listSplaUsage', p).then(json => {
        this.rows = listOf(json, 'listSplaUsage', 'splausage').map((r, i) => ({ ...r, rk: i }))
      }).catch(e => { this.error = errText(e); this.rows = [] }).finally(() => { this.loading = false })
    },
    refresh () {
      this.refreshing = true
      this.note = ''
      postAPI('refreshSplaUsage', {}).then(json => {
        const r = (json.refreshsplausageresponse || {})
        this.note = this.$t('label.spla.refreshed') + ' ' + r.day + ': ' + r.vms + ' VMs, ' + r.units + ' ' + this.$t('label.spla.units')
        this.load()
      }).catch(e => { this.error = errText(e) }).finally(() => { this.refreshing = false })
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
</style>
