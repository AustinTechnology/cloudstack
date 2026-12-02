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
  <div class="spla-reports">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.reports') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-input v-model:value="month" type="month" style="width: 160px" />
        <a-button type="primary" :loading="generating" @click="generate"><sync-outlined /> {{ $t('label.spla.report.generate') }}</a-button>
        <a-button @click="load"><reload-outlined /></a-button>
        <span class="spacer" />
        <a-button @click="openAdjustment()"><plus-outlined /> {{ $t('label.spla.report.adjustment.add') }}</a-button>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-alert v-if="note" type="success" show-icon :message="note" style="margin-bottom: 12px" />
      <a-alert
        type="info"
        show-icon
        :message="$t('label.spla.report.offset')"
        style="margin-bottom: 12px" />
      <a-table
        size="small"
        row-key="id"
        :loading="loading"
        :columns="columns"
        :data-source="reports"
        :pagination="{ pageSize: 12, showSizeChanger: false }"
        :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'period'">
            <a @click="open(record)"><strong>{{ text }}</strong></a>
            <a-tooltip :title="record.id"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'state'">
            <a-tag :color="text === 'final' ? 'green' : 'orange'">{{ text }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'generated' || column.dataIndex === 'finalised'">{{ when(text) }}</template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a @click="open(record)">{{ $t('label.spla.report.lines') }}</a>
            <a-divider type="vertical" />
            <a @click="download(record)">{{ $t('label.spla.report.export') }}</a>
            <template v-if="record.state === 'draft'">
              <a-divider type="vertical" />
              <a @click="finalise(record)">{{ $t('label.spla.report.finalise') }}</a>
            </template>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-card
      v-if="current"
      :bordered="false"
      style="margin-top: 12px">
      <template #title>
        {{ current.period }}
        <a-tag :color="current.state === 'final' ? 'green' : 'orange'" style="margin-left: 8px">{{ current.state }}</a-tag>
        <span v-if="current.exportsha256" class="hash">SHA-256 {{ current.exportsha256 }}</span>
      </template>
      <div class="toolbar">
        <a-select
          v-model:value="section"
          style="width: 190px"
          :options="sectionOptions"
          @change="loadLines" />
        <a-input
          v-model:value="productkey"
          allow-clear
          :placeholder="$t('label.spla.key')"
          style="width: 170px"
          @press-enter="loadLines" />
        <span class="spacer" />
        <a-button @click="current = null">{{ $t('label.close') }}</a-button>
      </div>
      <a-tabs v-model:activeKey="tab">
        <a-tab-pane key="lines" :tab="$t('label.spla.report.lines')">
          <a-table
            size="small"
            row-key="rk"
            :loading="linesLoading"
            :columns="lineColumns"
            :data-source="lines"
            :pagination="{ pageSize: 25, showSizeChanger: false }"
            :scroll="{ x: 'max-content' }">
            <template #bodyCell="{ column, record, text }">
              <template v-if="column.dataIndex === 'section'">
                <a-tag :color="sectionColor(text)">{{ text }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'client'">
                {{ text }}
                <a-tooltip v-if="record.haloclientid" :title="'Halo ' + record.haloclientid"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
              </template>
              <template v-else-if="column.dataIndex === 'quantity'">{{ fmt(text) }}</template>
              <template v-else-if="column.dataIndex === 'basisnote'">
                {{ text }}
                <div v-if="record.adjustsperiod" class="sub">{{ $t('label.spla.report.adjusts') }} {{ record.adjustsperiod }}</div>
                <div v-if="record.detail" class="sub">{{ record.detail }}</div>
              </template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="exceptions" :tab="$t('label.spla.exceptions') + ' (' + exceptions.length + ')'">
          <a-table
            size="small"
            row-key="rk"
            :columns="exceptionColumns"
            :data-source="exceptions"
            :pagination="{ pageSize: 25, showSizeChanger: false }">
            <template #emptyText>{{ $t('label.spla.none') }}</template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
      <div class="toolbar" style="margin-top: 12px">
        <a-button @click="download(current)"><download-outlined /> {{ $t('label.spla.report.export') }}</a-button>
        <a-button v-if="current.state === 'draft'" type="primary" @click="finalise(current)">{{ $t('label.spla.report.finalise') }}</a-button>
        <a-button v-if="current.state === 'draft'" @click="regenerate(current)">{{ $t('label.spla.report.regenerate') }}</a-button>
      </div>
    </a-card>

    <a-modal
      v-model:visible="formOpen"
      :title="$t('label.spla.report.adjustment.add')"
      width="620px"
      :confirm-loading="saving"
      :ok-text="$t('label.save')"
      @ok="saveAdjustment">
      <a-alert v-if="formError" type="error" show-icon :message="formError" style="margin-bottom: 12px" />
      <a-alert
        type="info"
        show-icon
        :message="$t('label.spla.report.adjustment.text')"
        style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item :label="$t('label.spla.report.adjusts')">
              <a-select v-model:value="form.adjustsperiod" :options="finalPeriods" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="$t('label.spla.report.adjustment.into')">
              <a-input v-model:value="form.month" type="month" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item :label="$t('label.spla.key')">
          <a-select
            v-model:value="form.productkey"
            show-search
            option-filter-prop="label"
            :options="products" />
        </a-form-item>
        <a-form-item :label="$t('label.domain')">
          <a-select
            v-model:value="form.domainid"
            allow-clear
            show-search
            option-filter-prop="label"
            :options="domains" />
        </a-form-item>
        <a-form-item :label="$t('label.spla.quantity')" :extra="$t('label.spla.report.adjustment.quantity.text')">
          <a-input v-model:value="form.quantity" />
        </a-form-item>
        <a-form-item :label="$t('label.spla.reason')">
          <a-textarea v-model:value="form.reason" :rows="2" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText, dateTime, num } from './util'

const SECTIONS = ['', 'total', 'customer', 'internal', 'austin_host', 'adjustment', 'exempt']
const COLORS = { total: 'blue', customer: 'green', internal: 'purple', austin_host: 'cyan', adjustment: 'orange', exempt: 'default' }

export default {
  name: 'SplaReports',
  data () {
    return {
      reports: [],
      loading: false,
      generating: false,
      error: '',
      note: '',
      month: this.previousMonth(),
      current: null,
      tab: 'lines',
      section: '',
      productkey: '',
      lines: [],
      linesLoading: false,
      exceptions: [],
      formOpen: false,
      saving: false,
      formError: '',
      form: { adjustsperiod: undefined, month: '', productkey: undefined, domainid: undefined, quantity: '', reason: '' },
      products: [],
      domains: []
    }
  },
  computed: {
    columns () {
      return [
        { title: this.$t('label.spla.period'), dataIndex: 'period' },
        { title: this.$t('label.state'), dataIndex: 'state' },
        { title: this.$t('label.spla.report.generated'), dataIndex: 'generated' },
        { title: this.$t('label.spla.report.finalised'), dataIndex: 'finalised' },
        { title: this.$t('label.spla.report.lines'), dataIndex: 'linecount', align: 'right' },
        { title: this.$t('label.spla.report.adjustments'), dataIndex: 'adjustmentcount', align: 'right' },
        { title: '', dataIndex: 'actions' }
      ]
    },
    lineColumns () {
      return [
        { title: this.$t('label.spla.report.section'), dataIndex: 'section' },
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.spla.report.customer'), dataIndex: 'client' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'quantity', align: 'right' },
        { title: this.$t('label.spla.report.vms'), dataIndex: 'vmcount', align: 'right' },
        { title: this.$t('label.spla.note'), dataIndex: 'basisnote' }
      ]
    },
    exceptionColumns () {
      return [
        { title: this.$t('label.spla.key'), dataIndex: 'product' },
        { title: this.$t('label.spla.subject'), dataIndex: 'subject' },
        { title: this.$t('label.spla.report.code'), dataIndex: 'code' },
        { title: this.$t('label.spla.note'), dataIndex: 'detail' }
      ]
    },
    sectionOptions () {
      return SECTIONS.map(s => ({ value: s, label: s || this.$t('label.spla.report.all.sections') }))
    },
    finalPeriods () {
      return this.reports.filter(r => r.state === 'final').map(r => ({ value: r.period, label: r.period }))
    }
  },
  created () {
    this.load()
  },
  methods: {
    fmt: num,
    when: dateTime,
    sectionColor (s) {
      return COLORS[s] || 'default'
    },
    previousMonth () {
      const d = new Date()
      d.setUTCDate(1)
      d.setUTCMonth(d.getUTCMonth() - 1)
      return d.toISOString().slice(0, 7)
    },
    load () {
      this.loading = true
      this.error = ''
      callAPI('listSplaReports', {}).then(json => {
        this.reports = listOf(json, 'listSplaReports', 'splareport')
        if (this.current) {
          this.current = this.reports.find(r => r.id === this.current.id) || null
        }
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    generate () {
      this.generating = true
      this.note = ''
      this.error = ''
      postAPI('generateSplaReport', { period: 'halo:' + this.month }).then(json => {
        const r = json.generatesplareportresponse || {}
        this.note = this.$t('label.spla.report.generated.text') + ' ' + r.period + ' (' + r.linecount + ' ' + this.$t('label.spla.report.lines') + ')'
        this.load()
        this.open(r)
      }).catch(e => { this.error = errText(e) }).finally(() => { this.generating = false })
    },
    regenerate (record) {
      this.generating = true
      postAPI('generateSplaReport', { period: record.period }).then(() => { this.load(); this.open(record) }).catch(e => { this.error = errText(e) }).finally(() => { this.generating = false })
    },
    open (record) {
      this.current = record
      this.tab = 'lines'
      this.section = ''
      this.productkey = ''
      this.exceptions = this.parseExceptions(record.exceptions)
      this.loadLines()
    },
    parseExceptions (text) {
      try {
        return (text ? JSON.parse(text) : []).map((e, i) => ({ ...e, rk: i }))
      } catch (e) {
        return []
      }
    },
    loadLines () {
      if (!this.current) return
      this.linesLoading = true
      const p = { id: this.current.id }
      if (this.section) p.section = this.section
      if (this.productkey) p.productkey = this.productkey
      callAPI('listSplaReportLines', p).then(json => {
        this.lines = listOf(json, 'listSplaReportLines', 'splareportline').map((l, i) => ({ ...l, rk: i }))
      }).catch(e => { this.error = errText(e); this.lines = [] }).finally(() => { this.linesLoading = false })
    },
    finalise (record) {
      this.$confirm({
        title: this.$t('label.spla.report.finalise') + ' ' + record.period,
        content: this.$t('label.spla.report.finalise.text'),
        okText: this.$t('label.spla.report.finalise'),
        onOk: () => postAPI('finalizeSplaReport', { id: record.id }).then(() => {
          this.note = this.$t('label.spla.report.finalised.text') + ' ' + record.period
          this.load()
        }).catch(e => { this.error = errText(e) })
      })
    },
    download (record) {
      this.error = ''
      callAPI('exportSplaReport', { id: record.id, format: 'csv' }).then(json => {
        const r = json.exportsplareportresponse || {}
        const bin = atob(r.data || '')
        const bytes = new Uint8Array(bin.length)
        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i)
        const url = URL.createObjectURL(new Blob([bytes], { type: r.contenttype || 'application/zip' }))
        const a = document.createElement('a')
        a.href = url
        a.download = r.filename || 'spla-report.zip'
        document.body.appendChild(a)
        a.click()
        document.body.removeChild(a)
        URL.revokeObjectURL(url)
        this.note = (r.filename || '') + ' SHA-256 ' + (r.sha256 || '')
      }).catch(e => { this.error = errText(e) })
    },
    openAdjustment () {
      this.form = { adjustsperiod: this.finalPeriods.length ? this.finalPeriods[0].value : undefined, month: new Date().toISOString().slice(0, 7), productkey: undefined, domainid: undefined, quantity: '', reason: '' }
      this.formError = ''
      this.formOpen = true
      if (!this.products.length) {
        callAPI('listSplaProducts', {}).then(json => {
          this.products = listOf(json, 'listSplaProducts', 'splaproduct').filter(p => p.reportable && p.latest).map(p => ({ value: p.productkey, label: p.productkey + ' (' + p.name + ')' }))
        })
        callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
          this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
        })
      }
    },
    saveAdjustment () {
      const f = this.form
      const p = { period: 'halo:' + f.month, adjustsperiod: f.adjustsperiod, productkey: f.productkey, quantity: f.quantity, reason: f.reason }
      if (f.domainid) p.domainid = f.domainid
      this.saving = true
      this.formError = ''
      postAPI('createSplaReportAdjustment', p).then(() => {
        this.formOpen = false
        this.note = this.$t('label.spla.report.adjustment.saved') + ' ' + p.period
        this.load()
      }).catch(e => { this.formError = errText(e) }).finally(() => { this.saving = false })
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
.hash { margin-left: 12px; font-size: 12px; color: #888; font-family: monospace; }
.sub { font-size: 12px; color: #888; }
</style>
