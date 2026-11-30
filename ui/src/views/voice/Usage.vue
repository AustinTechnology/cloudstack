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
  <div class="voice-usage">
    <page-header :title="$t('label.voice.usage')" />
    <a-card :bordered="false" style="margin-top: 12px">
      <a-tabs v-model:activeKey="tab" @change="onTab">
        <!-- Call records -->
        <a-tab-pane key="calls" :tab="$t('label.voice.cdr.calls')">
          <div class="toolbar">
            <a-input v-model:value="f.start" type="date" style="width: 160px" />
            <a-input v-model:value="f.end" type="date" style="width: 160px" />
            <a-select
              v-if="domains.length > 1"
              v-model:value="f.domainid"
              show-search
              allow-clear
              option-filter-prop="label"
              :placeholder="$t('label.voice.cdr.customer')"
              style="width: 220px"
              :options="domains" />
            <a-select v-model:value="f.direction" allow-clear :placeholder="$t('label.voice.cdr.direction')" style="width: 130px" :options="directionOptions" />
            <a-select v-model:value="f.category" allow-clear :placeholder="$t('label.voice.cdr.category')" style="width: 150px" :options="categoryOptions" />
            <a-input v-model:value="f.trunk" allow-clear :placeholder="$t('label.voice.cdr.trunk')" style="width: 130px" />
            <a-input v-model:value="f.keyword" allow-clear :placeholder="$t('label.voice.cdr.number.contains')" style="width: 170px" @press-enter="loadCalls(1)" />
            <a-button type="primary" :loading="loading.calls" @click="loadCalls(1)">{{ $t('label.voice.cdr.search') }}</a-button>
            <span class="spacer" />
            <a-button :disabled="!calls.length" @click="exportCsv(calls, callsCsvName)"><download-outlined /> {{ $t('label.voice.cdr.export') }}</a-button>
          </div>
          <a-alert v-if="rangeError" type="warning" show-icon :message="rangeError" style="margin-bottom: 12px" />
          <a-table
            size="small"
            row-key="id"
            :loading="loading.calls"
            :columns="callColumns"
            :data-source="calls"
            :pagination="{ current: page, pageSize: pageSize, total: total, showSizeChanger: false, showTotal: t => t + ' ' + $t('label.voice.cdr.calls.count') }"
            :scroll="{ x: 'max-content' }"
            @change="p => loadCalls(p.current)">
            <template #bodyCell="{ column, text, record }">
              <template v-if="column.dataIndex === 'starttime'">{{ when(text) }}</template>
              <template v-else-if="column.dataIndex === 'duration'">{{ hms(text) }}</template>
              <template v-else-if="column.dataIndex === 'trunk'">{{ record.trunkalias || text }}</template>
              <template v-else-if="column.dataIndex === 'state'"><a-badge :status="text === 'ANSWERED' ? 'success' : 'warning'" :text="text === 'ANSWERED' ? $t('label.voice.cdr.answered') : $t('label.voice.cdr.unanswered')" /></template>
              <template v-else-if="column.dataIndex === 'chargeex'">
                <template v-if="record.included"><a-tag>{{ $t('label.voice.cdr.included') }}</a-tag></template>
                <template v-else-if="text !== null && text !== undefined">{{ money(text, 4) }}</template>
                <template v-else>—</template>
              </template>
              <template v-else-if="column.dataIndex === 'costex'">{{ text === undefined || text === null ? '' : money(text, 4) }}</template>
              <template v-else-if="column.dataIndex === 'flags'">
                <a-tag v-if="record.billed" color="blue">{{ $t('label.voice.cdr.billed') }}</a-tag>
                <a-tag v-if="record.rateerror" color="red">{{ record.rateerror }}</a-tag>
                <a-tag v-if="record.exception" color="orange">{{ record.exception }}</a-tag>
              </template>
            </template>
          </a-table>
        </a-tab-pane>

        <!-- Usage -->
        <a-tab-pane key="usage" :tab="$t('label.voice.cdr.usage')">
          <div class="toolbar">
            <a-input v-model:value="u.start" type="date" style="width: 160px" />
            <a-input v-model:value="u.end" type="date" style="width: 160px" />
            <a-select
              v-if="domains.length > 1"
              v-model:value="u.domainid"
              show-search
              allow-clear
              option-filter-prop="label"
              :placeholder="$t('label.voice.cdr.customer')"
              style="width: 220px"
              :options="domains" />
            <a-button type="primary" :loading="loading.usage" @click="loadUsage">{{ $t('label.voice.cdr.search') }}</a-button>
          </div>
          <a-row :gutter="[16, 16]" style="margin-bottom: 16px">
            <a-col :xs="12" :md="admin ? 5 : 8"><a-statistic :title="$t('label.voice.cdr.stat.calls')" :value="totals.calls" /></a-col>
            <a-col :xs="12" :md="admin ? 5 : 8"><a-statistic :title="$t('label.voice.cdr.stat.minutes')" :value="Math.round(totals.seconds / 60)" /></a-col>
            <a-col :xs="12" :md="admin ? 5 : 8"><a-statistic :title="$t('label.voice.cdr.stat.charges')" :value="totals.charge" prefix="$" :precision="2" /></a-col>
            <a-col v-if="admin" :xs="12" :md="5"><a-statistic :title="$t('label.voice.cdr.stat.cost')" :value="totals.cost" prefix="$" :precision="2" /></a-col>
            <a-col v-if="admin" :xs="12" :md="4"><a-statistic :title="$t('label.voice.cdr.stat.margin')" :value="totals.charge - totals.cost" prefix="$" :precision="2" /></a-col>
          </a-row>
          <a-row :gutter="[24, 24]">
            <a-col :span="24" :xl="12">
              <h4>{{ $t('label.voice.cdr.by.day') }}</h4>
              <div v-for="d in byDay" :key="d.day" class="day-row">
                <span class="day-label">{{ d.day }}</span>
                <span class="day-bar"><span class="day-fill" :style="{ width: d.pct + '%' }" /></span>
                <span class="day-num">{{ Math.round(d.seconds / 60) }} min · {{ money(d.charge, 2) }}</span>
              </div>
              <p v-if="!byDay.length" class="sub">{{ $t('label.voice.cdr.none') }}</p>
            </a-col>
            <a-col :span="24" :xl="12">
              <h4>{{ $t('label.voice.cdr.by.category') }}</h4>
              <a-table size="small" :pagination="false" row-key="key" :data-source="byCategory" :columns="rollupColumns($t('label.voice.cdr.category'))" />
              <h4 v-if="byCustomer.length > 1" style="margin-top: 16px">{{ $t('label.voice.cdr.by.customer') }}</h4>
              <a-table
                v-if="byCustomer.length > 1"
                size="small"
                :pagination="{ pageSize: 8, showSizeChanger: false }"
                row-key="key"
                :data-source="byCustomer"
                :columns="rollupColumns($t('label.voice.cdr.customer'))" />
            </a-col>
          </a-row>
        </a-tab-pane>

        <!-- Billing preview -->
        <a-tab-pane key="billing" :tab="$t('label.voice.cdr.billing')">
          <a-alert type="info" show-icon :message="$t('label.voice.cdr.billing.note')" :description="$t('label.voice.cdr.billing.note.text')" style="margin-bottom: 12px" />
          <div class="toolbar">
            <a-input v-model:value="b.period" type="month" style="width: 170px" @change="loadBilling" />
            <a-select
              v-if="domains.length > 1"
              v-model:value="b.domainid"
              show-search
              allow-clear
              option-filter-prop="label"
              :placeholder="$t('label.voice.cdr.customer')"
              style="width: 220px"
              :options="domains"
              @change="loadBilling" />
            <a-button :loading="loading.billing" @click="loadBilling"><reload-outlined /> {{ $t('label.voice.core.refresh') }}</a-button>
          </div>
          <a-table
            size="small"
            row-key="key"
            :loading="loading.billing"
            :columns="billingColumns"
            :data-source="billingLines"
            :pagination="false"
            :scroll="{ x: 'max-content' }">
            <template #bodyCell="{ column, text, record }">
              <template v-if="column.dataIndex === 'kind'">
                <a-tag :color="{ calls: 'blue', trueup: 'gold', did: 'green' }[text]">{{ $t('label.voice.cdr.kind.' + text) }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'amountex'"><strong>{{ money(text, 2) }}</strong></template>
              <template v-else-if="column.dataIndex === 'unitpriceex'">{{ money(text, 2) }}</template>
              <template v-else-if="column.dataIndex === 'state'">
                <a-tag v-if="text === 'applied'" color="blue">{{ $t('label.voice.cdr.state.applied') }}</a-tag>
                <a-tooltip v-else-if="!record.ready" :title="record.reasons">
                  <a-tag color="orange">{{ $t('label.voice.cdr.state.blocked') }}</a-tag>
                </a-tooltip>
                <a-tag v-else color="green">{{ $t('label.voice.cdr.state.ready') }}</a-tag>
              </template>
            </template>
          </a-table>
          <div v-for="t in billingTotals" :key="t.domain" class="sub" style="margin-top: 6px">
            {{ t.domain }}: <strong>{{ money(t.amount, 2) }}</strong> {{ $t('label.voice.cdr.ex.gst') }}
            <template v-if="t.reasons"> · {{ t.reasons }}</template>
          </div>
        </a-tab-pane>

        <!-- Unattributed (Root Admin) -->
        <a-tab-pane v-if="canUnattributed" key="unattributed" :tab="$t('label.voice.cdr.unattributed')">
          <a-alert type="info" show-icon :message="$t('label.voice.cdr.unattributed.text')" style="margin-bottom: 12px" />
          <div class="toolbar">
            <a-input v-model:value="un.start" type="date" style="width: 160px" />
            <a-input v-model:value="un.end" type="date" style="width: 160px" />
            <a-button type="primary" :loading="loading.un" @click="loadUnattributed(1)">{{ $t('label.voice.cdr.search') }}</a-button>
          </div>
          <a-table
            size="small"
            row-key="id"
            :loading="loading.un"
            :columns="unColumns"
            :data-source="unattributed"
            :pagination="{ current: unPage, pageSize: pageSize, total: unTotal, showSizeChanger: false }"
            :scroll="{ x: 'max-content' }"
            @change="p => loadUnattributed(p.current)">
            <template #bodyCell="{ column, text }">
              <template v-if="column.dataIndex === 'starttime'">{{ when(text) }}</template>
              <template v-else-if="column.dataIndex === 'duration'">{{ hms(text) }}</template>
              <template v-else-if="column.dataIndex === 'costex'">{{ text === undefined || text === null ? '' : money(text, 4) }}</template>
            </template>
          </a-table>
        </a-tab-pane>

        <!-- OTW invoice checks (Root Admin) -->
        <a-tab-pane v-if="canReconcile" key="reconcile" :tab="$t('label.voice.cdr.reconcile')">
          <a-alert type="info" show-icon :message="$t('label.voice.cdr.reconcile.note')" :description="$t('label.voice.cdr.reconcile.note.text')" style="margin-bottom: 12px" />
          <a-table
            size="small"
            row-key="id"
            :loading="loading.rec"
            :columns="recColumns"
            :data-source="reconciliations"
            :pagination="false"
            :scroll="{ x: 'max-content' }">
            <template #bodyCell="{ column, text, record }">
              <template v-if="column.dataIndex === 'state'">
                <a-tag :color="{ reconciled: 'green', mismatch: 'red', accepted: 'blue', fetched: 'default' }[text]">{{ text }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'insertedrows'">
                {{ text }}<span v-if="record.insertedinclosed" class="sub"> ({{ record.insertedinclosed }} {{ $t('label.voice.cdr.in.closed') }})</span>
              </template>
              <template v-else-if="column.dataIndex === 'invoicetotal'">{{ text === undefined ? '' : money(text, 2) }} / {{ record.cdrtotal === undefined ? '' : money(record.cdrtotal, 2) }}</template>
              <template v-else-if="column.key === 'actions'">
                <a-button v-if="record.state === 'mismatch'" size="small" @click="openAccept(record)">{{ $t('label.voice.cdr.accept') }}</a-button>
                <span v-else-if="record.acceptreason" class="sub">{{ record.acceptreason }}</span>
                <span v-else-if="record.detail" class="sub">{{ record.detail }}</span>
              </template>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <a-modal v-model:visible="accept.open" :title="$t('label.voice.cdr.accept')" :confirm-loading="accept.busy" @ok="doAccept">
      <p>{{ accept.record && accept.record.invoice }}: {{ accept.record && accept.record.detail }}</p>
      <a-textarea v-model:value="accept.reason" :rows="3" :placeholder="$t('label.voice.cdr.accept.reason')" />
    </a-modal>
  </div>
</template>

<script>
import { callAPI } from '@/api'
import PageHeader from './components/PageHeader.vue'
import { hasApi } from './access'
import { listOf } from './util'

const PAGE = 100

function isoDay (d) {
  // yyyy-MM-dd of a Date in AWST, so the pickers agree with the server's usage days
  return new Date(d).toLocaleDateString('en-CA', { timeZone: 'Australia/Perth' })
}

function daysAgo (n) {
  return isoDay(Date.now() - n * 86400000)
}

export default {
  name: 'VoiceUsage',
  components: { PageHeader },
  data () {
    return {
      tab: 'calls',
      pageSize: PAGE,
      domains: [],
      f: { start: daysAgo(6), end: daysAgo(0), domainid: undefined, direction: undefined, category: undefined, trunk: '', keyword: '' },
      calls: [],
      total: 0,
      page: 1,
      u: { start: daysAgo(29), end: daysAgo(0), domainid: undefined },
      usage: [],
      b: { period: new Date().toISOString().slice(0, 7), domainid: undefined },
      billingLines: [],
      un: { start: daysAgo(30), end: daysAgo(0) },
      unattributed: [],
      unTotal: 0,
      unPage: 1,
      reconciliations: [],
      loading: { calls: false, usage: false, billing: false, un: false, rec: false },
      rangeError: '',
      accept: { open: false, busy: false, record: null, reason: '' }
    }
  },
  computed: {
    admin () { return hasApi('listVoiceUnattributedCalls') },
    canUnattributed () { return hasApi('listVoiceUnattributedCalls') },
    canReconcile () { return hasApi('listVoiceCdrReconciliations') },
    callsCsvName () { return 'voice-calls-' + this.f.start + '-' + this.f.end + '.csv' },
    directionOptions () {
      return [{ value: 'inbound', label: this.$t('label.voice.cdr.inbound') }, { value: 'outbound', label: this.$t('label.voice.cdr.outbound') }]
    },
    categoryOptions () {
      return ['national', 'mobile', '13', '1300', '1800', 'operator', 'international', 'excluded'].map(c => ({ value: c, label: c }))
    },
    callColumns () {
      const cols = [
        { title: this.$t('label.voice.cdr.start.awst'), dataIndex: 'starttime' },
        { title: this.$t('label.voice.cdr.customer'), dataIndex: 'domain' },
        { title: this.$t('label.voice.cdr.trunk'), dataIndex: 'trunk' },
        { title: this.$t('label.voice.cdr.direction'), dataIndex: 'direction' },
        { title: this.$t('label.voice.cdr.from'), dataIndex: 'source' },
        { title: this.$t('label.voice.cdr.to'), dataIndex: 'destination' },
        { title: this.$t('label.voice.cdr.category'), dataIndex: 'category' },
        { title: this.$t('label.voice.cdr.duration'), dataIndex: 'duration', align: 'right' },
        { title: this.$t('label.voice.cdr.result'), dataIndex: 'state' }
      ]
      if (this.admin) cols.push({ title: this.$t('label.voice.cdr.cost'), dataIndex: 'costex', align: 'right' })
      cols.push({ title: this.$t('label.voice.cdr.charge'), dataIndex: 'chargeex', align: 'right' })
      cols.push({ title: '', dataIndex: 'flags' })
      return cols
    },
    unColumns () {
      return [
        { title: this.$t('label.voice.cdr.start.awst'), dataIndex: 'starttime' },
        { title: this.$t('label.voice.cdr.direction'), dataIndex: 'direction' },
        { title: this.$t('label.voice.cdr.from'), dataIndex: 'source' },
        { title: this.$t('label.voice.cdr.to'), dataIndex: 'destination' },
        { title: this.$t('label.voice.cdr.trunk'), dataIndex: 'trunk' },
        { title: this.$t('label.voice.cdr.rateplan'), dataIndex: 'rateplan' },
        { title: this.$t('label.voice.cdr.duration'), dataIndex: 'duration', align: 'right' },
        { title: this.$t('label.voice.cdr.cost'), dataIndex: 'costex', align: 'right' }
      ]
    },
    billingColumns () {
      return [
        { title: this.$t('label.voice.cdr.customer'), dataIndex: 'domain' },
        { title: this.$t('label.voice.cdr.halo.line'), dataIndex: 'kind' },
        { title: this.$t('label.voice.cdr.item'), dataIndex: 'description' },
        { title: this.$t('label.voice.cdr.quantity'), dataIndex: 'quantity', align: 'right' },
        { title: this.$t('label.voice.cdr.unit.price'), dataIndex: 'unitpriceex', align: 'right' },
        { title: this.$t('label.voice.cdr.amount.ex'), dataIndex: 'amountex', align: 'right' },
        { title: this.$t('label.voice.cdr.state'), dataIndex: 'state' }
      ]
    },
    recColumns () {
      return [
        { title: this.$t('label.voice.cdr.invoice'), dataIndex: 'invoice' },
        { title: this.$t('label.voice.cdr.invoice.date'), dataIndex: 'invoicedate' },
        { title: this.$t('label.voice.cdr.invoice.rows'), dataIndex: 'invoicerows', align: 'right' },
        { title: this.$t('label.voice.cdr.present.rows'), dataIndex: 'presentrows', align: 'right' },
        { title: this.$t('label.voice.cdr.inserted.rows'), dataIndex: 'insertedrows', align: 'right' },
        { title: this.$t('label.voice.cdr.extra.rows'), dataIndex: 'extrarows', align: 'right' },
        { title: this.$t('label.voice.cdr.invoice.total'), dataIndex: 'invoicetotal', align: 'right' },
        { title: this.$t('label.voice.cdr.state'), dataIndex: 'state' },
        { title: '', key: 'actions' }
      ]
    },
    totals () {
      const t = { calls: 0, seconds: 0, charge: 0, cost: 0 }
      for (const r of this.usage) {
        t.calls += r.calls
        t.seconds += r.seconds
        t.charge += parseFloat(r.chargeex || 0)
        t.cost += parseFloat(r.costex || 0)
      }
      return t
    },
    byDay () {
      const m = {}
      for (const r of this.usage) {
        const d = m[r.day] || (m[r.day] = { day: r.day, seconds: 0, charge: 0 })
        d.seconds += r.seconds
        d.charge += parseFloat(r.chargeex || 0)
      }
      const rows = Object.values(m).sort((a, b) => a.day < b.day ? 1 : -1)
      const max = Math.max(1, ...rows.map(r => r.seconds))
      return rows.map(r => ({ ...r, pct: Math.round(100 * r.seconds / max) }))
    },
    byCategory () { return this.rollup(r => r.category) },
    byCustomer () { return this.rollup(r => r.domain || '—') },
    billingTotals () {
      const m = {}
      for (const l of this.billingLines) {
        const t = m[l.domain] || (m[l.domain] = { domain: l.domain, amount: 0, reasons: '' })
        t.amount += parseFloat(l.amountex || 0)
        if (l.reasons) t.reasons = l.reasons
      }
      return Object.values(m)
    }
  },
  mounted () {
    this.loadDomains()
    this.loadCalls(1)
  },
  methods: {
    when (t) {
      return t ? new Date(t).toLocaleString('en-AU', { timeZone: 'Australia/Perth', dateStyle: 'medium', timeStyle: 'medium' }) : ''
    },
    hms (sec) {
      const s = Number(sec) || 0
      return Math.floor(s / 3600) + ':' + String(Math.floor((s % 3600) / 60)).padStart(2, '0') + ':' + String(s % 60).padStart(2, '0')
    },
    money (v, dp) {
      return '$' + (parseFloat(v) || 0).toFixed(dp)
    },
    fail (e) {
      this.$notification.error({ message: this.$t('label.error'), description: (e && (e.message || e.response?.headers?.['x-description'])) || String(e), duration: 0 })
    },
    loadDomains () {
      callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
        this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
      }).catch(() => { this.domains = [] })
    },
    onTab (key) {
      if (key === 'usage' && !this.usage.length) this.loadUsage()
      if (key === 'billing' && !this.billingLines.length) this.loadBilling()
      if (key === 'unattributed' && !this.unattributed.length) this.loadUnattributed(1)
      if (key === 'reconcile' && !this.reconciliations.length) this.loadReconciliations()
    },
    checkRange (start, end) {
      const days = (new Date(end) - new Date(start)) / 86400000
      if (isNaN(days) || days < 0 || days > 30) {
        this.rangeError = this.$t('label.voice.cdr.range.error')
        return false
      }
      this.rangeError = ''
      return true
    },
    loadCalls (page) {
      if (!this.checkRange(this.f.start, this.f.end)) return
      this.page = page
      this.loading.calls = true
      const args = { startdate: this.f.start, enddate: this.f.end, page: page, pagesize: PAGE }
      if (this.f.domainid) args.domainid = this.f.domainid
      if (this.f.direction) args.direction = this.f.direction
      if (this.f.category) args.category = this.f.category
      if (this.f.trunk) args.trunk = this.f.trunk
      if (this.f.keyword) args.keyword = this.f.keyword
      callAPI('listVoiceCdrs', args).then(json => {
        this.calls = listOf(json, 'listVoiceCdrs', 'voicecdr')
        this.total = (json.listvoicecdrsresponse && json.listvoicecdrsresponse.count) || this.calls.length
      }).catch(this.fail).finally(() => { this.loading.calls = false })
    },
    loadUsage () {
      this.loading.usage = true
      const args = { startdate: this.u.start, enddate: this.u.end }
      if (this.u.domainid) args.domainid = this.u.domainid
      callAPI('listVoiceUsage', args).then(json => {
        this.usage = listOf(json, 'listVoiceUsage', 'voiceusage')
      }).catch(this.fail).finally(() => { this.loading.usage = false })
    },
    rollup (key) {
      const m = {}
      for (const r of this.usage) {
        const k = key(r)
        const t = m[k] || (m[k] = { key: k, label: k, calls: 0, seconds: 0, charge: 0, cost: 0 })
        t.calls += r.calls
        t.seconds += r.seconds
        t.charge += parseFloat(r.chargeex || 0)
        t.cost += parseFloat(r.costex || 0)
      }
      return Object.values(m).sort((a, b) => b.charge - a.charge)
    },
    rollupColumns (first) {
      const cols = [
        { title: first, dataIndex: 'label' },
        { title: this.$t('label.voice.cdr.stat.calls'), dataIndex: 'calls', align: 'right' },
        { title: this.$t('label.voice.cdr.stat.minutes'), dataIndex: 'seconds', align: 'right', customRender: ({ text }) => Math.round(text / 60) },
        { title: this.$t('label.voice.cdr.charge'), dataIndex: 'charge', align: 'right', customRender: ({ text }) => this.money(text, 2) }
      ]
      if (this.admin) cols.push({ title: this.$t('label.voice.cdr.cost'), dataIndex: 'cost', align: 'right', customRender: ({ text }) => this.money(text, 2) })
      return cols
    },
    loadBilling () {
      if (!this.b.period) return
      this.loading.billing = true
      const args = { period: this.b.period }
      if (this.b.domainid) args.domainid = this.b.domainid
      callAPI('listVoiceBillingPreview', args).then(json => {
        this.billingLines = listOf(json, 'listVoiceBillingPreview', 'voicebillingline').map((l, i) => ({ ...l, key: i }))
      }).catch(this.fail).finally(() => { this.loading.billing = false })
    },
    loadUnattributed (page) {
      if (!this.checkRange(this.un.start, this.un.end)) return
      this.unPage = page
      this.loading.un = true
      callAPI('listVoiceUnattributedCalls', { startdate: this.un.start, enddate: this.un.end, page: page, pagesize: PAGE }).then(json => {
        this.unattributed = listOf(json, 'listVoiceUnattributedCalls', 'voicecdr')
        this.unTotal = (json.listvoiceunattributedcallsresponse && json.listvoiceunattributedcallsresponse.count) || this.unattributed.length
      }).catch(this.fail).finally(() => { this.loading.un = false })
    },
    loadReconciliations () {
      this.loading.rec = true
      callAPI('listVoiceCdrReconciliations').then(json => {
        this.reconciliations = listOf(json, 'listVoiceCdrReconciliations', 'voicecdrreconcile')
      }).catch(this.fail).finally(() => { this.loading.rec = false })
    },
    openAccept (record) {
      this.accept = { open: true, busy: false, record, reason: '' }
    },
    doAccept () {
      if (!this.accept.reason.trim()) return
      this.accept.busy = true
      callAPI('acceptVoiceCdrReconciliation', { id: this.accept.record.id, reason: this.accept.reason }).then(() => {
        this.accept.open = false
        this.loadReconciliations()
      }).catch(this.fail).finally(() => { this.accept.busy = false })
    },
    exportCsv (rows, name) {
      const cols = ['starttime', 'domain', 'trunk', 'direction', 'source', 'destination', 'category', 'duration', 'state', 'chargeex']
      if (this.admin) cols.push('costex')
      const esc = v => '"' + String(v === undefined || v === null ? '' : v).replace(/"/g, '""') + '"'
      const body = rows.map(r => cols.map(c => esc(c === 'starttime' ? new Date(r.starttime).toISOString() : r[c])).join(','))
      const blob = new Blob([[cols.join(','), ...body].join('\n')], { type: 'text/csv' })
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = name
      a.click()
    }
  }
}
</script>

<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 16px; flex-wrap: wrap; align-items: center; }
.spacer { flex: 1; }
.sub { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.day-row { display: flex; align-items: center; gap: 8px; margin-bottom: 4px; font-size: 12px; }
.day-label { width: 90px; color: rgba(0, 0, 0, 0.65); }
.day-bar { flex: 1; background: rgba(0, 0, 0, 0.06); height: 10px; border-radius: 5px; overflow: hidden; }
.day-fill { display: block; height: 100%; background: #1890ff; }
.day-num { width: 150px; text-align: right; color: rgba(0, 0, 0, 0.65); }
</style>
