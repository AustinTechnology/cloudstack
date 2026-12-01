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
  <div class="voice-frame">
    <a-card :bordered="false" class="vf-head">
      <a-breadcrumb>
        <a-breadcrumb-item><phone-outlined /> {{ $t('label.voice') }}</a-breadcrumb-item>
        <a-breadcrumb-item>
          <a v-if="record" @click="back">{{ title }}</a>
          <span v-else>{{ title }}</span>
        </a-breadcrumb-item>
        <a-breadcrumb-item v-if="record">{{ recordTitle }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>

    <!-- LIST -->
    <a-card v-if="!record && !missing" :bordered="false" style="margin-top: 12px">
      <slot name="list-top" />
      <div class="vf-toolbar">
        <a-input-search v-model:value="search" :placeholder="$t('label.voice.core.search')" allow-clear style="width: 260px" />
        <a-select
          v-if="domainOptions.length > 1"
          v-model:value="domainValue"
          :options="[{ value: '', label: $t('label.voice.core.domain') + ': all' }, ...domainOptions]"
          style="min-width: 190px" />
        <a-select
          v-for="f in filters"
          :key="f.key"
          v-model:value="filterValues[f.key]"
          :options="[{ value: '', label: f.label + ': all' }, ...f.options.map(o => typeof o === 'string' ? { value: o, label: o } : o)]"
          style="min-width: 170px" />
        <span class="spacer" />
        <a-button v-for="a in listActions" :key="a.key" :type="a.primary ? 'primary' : 'default'" :disabled="!!(a.disabled && a.disabled())" @click="runAction(a, null)">
          <template #icon><component :is="a.icon || 'plus-outlined'" /></template>
          {{ labelOf(a, null) }}
        </a-button>
      </div>
      <a-table
        size="middle"
        :loading="loading"
        :columns="columns"
        :data-source="filteredRows"
        :row-key="rowKey"
        :row-class-name="r => rowClass(r)"
        :pagination="{ pageSize: 20, showSizeChanger: false, showTotal: t => t + (t === 1 ? ' item' : ' items') }"
        :custom-row="r => ({ onClick: () => open(r), style: 'cursor: pointer' })"
        :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record: r, text }">
          <slot name="cell" :column="column" :record="r" :text="column.tenant && !text ? unassigned : text">
            <a v-if="column.link" @click.stop="open(r)">{{ text }}</a>
            <span v-else-if="column.tenant && !text" class="vf-unassigned">{{ unassigned }}</span>
            <template v-else>{{ text }}</template>
          </slot>
        </template>
        <template #emptyText>No items match.</template>
      </a-table>
    </a-card>

    <!-- DETAIL -->
    <template v-else-if="record">
      <a-card :bordered="false" style="margin-top: 12px">
        <div class="vf-detail-head">
          <div>
            <h2 style="margin: 0">
              <slot name="detail-title" :record="record">{{ recordTitle }}</slot>
            </h2>
            <slot name="detail-sub" :record="record" />
          </div>
          <div class="vf-actions">
            <a-button v-for="a in detailActions" :key="a.key" :danger="!!a.danger" @click="runAction(a, record)">
              <template #icon><component :is="a.icon || 'edit-outlined'" /></template>
              {{ labelOf(a, record) }}
            </a-button>
            <a-tooltip v-if="hiddenActions.length" title="Hidden: not allowed for your role, or not switched on for this domain">
              <a-tag><lock-outlined /> {{ $t('label.voice.core.not.available') }}: {{ hiddenActions.map(a => labelOf(a, record)).join(', ') }}</a-tag>
            </a-tooltip>
          </div>
        </div>
        <a-tabs v-model:activeKey="tab" style="margin-top: 8px">
          <a-tab-pane key="details" :tab="$t('label.voice.core.details')">
            <slot name="tab-details" :record="record">
              <a-descriptions bordered size="small" :column="1" :label-style="{ width: '240px' }">
                <a-descriptions-item v-for="([k, v]) in detailRows(record)" :key="k" :label="k">
                  <slot name="detail-value" :label="k" :value="v" :record="record">{{ v }}</slot>
                </a-descriptions-item>
              </a-descriptions>
            </slot>
          </a-tab-pane>
          <a-tab-pane v-for="t in tabs" :key="t.key" :tab="t.label">
            <slot :name="'tab-' + t.key" :record="record" :go-tab="k => tab = k" />
          </a-tab-pane>
          <a-tab-pane v-if="historyType" key="history" :tab="$t('label.voice.core.history')">
            <a-table
size="small"
:pagination="false"
row-key="id"
:columns="historyColumns"
:data-source="history"
:loading="historyLoading">
              <template #bodyCell="{ column, text }">
                <template v-if="column.dataIndex === 'created'">{{ fmtTime(text) }}</template>
              </template>
              <template #emptyText>{{ $t('label.voice.core.no.history') }}</template>
            </a-table>
          </a-tab-pane>
          <a-tab-pane v-if="jobsType" key="jobs" :tab="$t('label.voice.core.jobs')">
            <a-table
size="small"
:pagination="false"
row-key="id"
:columns="jobColumns"
:data-source="jobs"
:loading="jobsLoading">
              <template #bodyCell="{ column, text }">
                <template v-if="column.dataIndex === 'started'">{{ fmtTime(text) }}</template>
                <a-tag v-else-if="column.dataIndex === 'state'" :color="jobColor(text)">{{ text }}</a-tag>
              </template>
              <template #emptyText>{{ $t('label.voice.core.no.jobs') }}</template>
            </a-table>
          </a-tab-pane>
        </a-tabs>
      </a-card>
    </template>

    <a-card v-else :bordered="false" style="margin-top: 12px">
      <a-result status="404" :title="$t('label.voice.core.not.found')" :sub-title="$t('label.voice.core.not.found.text')">
        <template #extra><a-button @click="back">{{ $t('label.voice.core.back.to.list') }}</a-button></template>
      </a-result>
    </a-card>

    <action-modal
:visible="!!modalSpec"
:spec="modalSpec || {}"
:record="modalRecord"
:busy="busy"
@ok="onModalOk"
@cancel="modalSpec = null" />

    <a-modal :visible="!!secret" :title="secretTitle" :footer="null" :mask-closable="false" @cancel="closeSecret">
      <a-alert type="info" show-icon :message="secretNote" style="margin-bottom: 12px" />
      <div v-if="secretUser" style="margin-bottom: 4px; color: rgba(0, 0, 0, 0.45)">Username</div>
      <a-input-group v-if="secretUser" compact style="margin-bottom: 12px">
        <a-input :value="secretUser" readonly style="width: calc(100% - 90px); font-family: monospace" />
        <a-button @click="copyText(secretUser)"><copy-outlined /> {{ $t('label.voice.core.copy') }}</a-button>
      </a-input-group>
      <div v-if="secretUser" style="margin-bottom: 4px; color: rgba(0, 0, 0, 0.45)">Password</div>
      <a-input-group compact>
        <a-input :value="secret" readonly style="width: calc(100% - 90px); font-family: monospace" />
        <a-button type="primary" @click="copySecret"><copy-outlined /> {{ $t('label.voice.core.copy') }}</a-button>
      </a-input-group>
      <div v-if="secretUrl" style="margin-top: 16px">
        <a-button type="primary" ghost @click="openUrl(secretUrl)"><link-outlined /> Open PBX admin</a-button>
        <div style="margin-top: 6px; color: rgba(0, 0, 0, 0.45)">The PBX uses a self-signed certificate: the browser will warn once. Accept it to continue.</div>
      </div>
      <div style="text-align: right; margin-top: 16px"><a-button @click="closeSecret">{{ $t('label.voice.core.secret.done') }}</a-button></div>
    </a-modal>
  </div>
</template>

<script>
import { callAPI } from '@/api'
import ActionModal from './ActionModal.vue'
import { canUse } from '../access'
import { listOf, dateTime } from '../util'

// the Domain filter's value for rows that no domain owns
const NONE = '-'

// The shared list/detail frame of every Voice page. It is presentational: the page passes `rows` (from its own list API) and a `handler`
// that runs the action's API call and returns a Promise of { message, secret, navigate, back } (or throws); an action may carry its own `run(record,
// values)` instead (the shared Assign-to-domain action). `label` may be a function of the record. A filter may set a `default` value. Actions are offered by API
// (`api`) and, for the per-domain switches, by `perm(record)`; the server enforces both again. Revealed secrets live only in this component and
// are cleared when the dialog closes: they never reach the Vuex store.
export default {
  name: 'VoiceFrame',
  components: { ActionModal },
  props: {
    title: { type: String, required: true },
    rows: { type: Array, default: () => [] },
    loading: { type: Boolean, default: false },
    columns: { type: Array, default: () => [] },
    rowKey: { type: String, default: 'id' },
    searchFields: { type: Array, default: () => [] },
    filters: { type: Array, default: () => [] },
    rowClass: { type: Function, default: () => '' },
    // a Domain filter over rows that carry domainid/domain (shown when the rows span several domains); `domain` is emitted with the choice
    domainFilter: { type: Boolean, default: false },
    actions: { type: Array, default: () => [] },
    handler: { type: Function, default: () => ({}) },
    titleOf: { type: Function, default: r => r.id },
    detailRows: { type: Function, default: () => [] },
    tabs: { type: Array, default: () => [] },
    // resource type + id function for the History tab (listVoiceEvents) and the Jobs tab (listVoiceJobs)
    historyType: { type: String, default: null },
    historyKey: { type: Function, default: r => r.id },
    jobsType: { type: String, default: null }
  },
  emits: ['refresh', 'domain'],
  data () {
    return {
      search: '',
      domainValue: '',
      filterValues: Object.fromEntries(this.filters.map(f => [f.key, f.default || ''])),
      unassigned: 'Unassigned',
      tab: 'details',
      modalSpec: null,
      modalRecord: null,
      modalAction: null,
      busy: false,
      secret: null,
      secretTitle: 'SIP password',
      secretNote: '',
      secretUser: '',
      secretUrl: '',
      history: [],
      historyLoading: false,
      jobs: [],
      jobsLoading: false,
      timer: null,
      historyColumns: [
        { title: this.$t('label.voice.core.when.awst'), dataIndex: 'created', width: 200 },
        { title: this.$t('label.voice.core.user'), dataIndex: 'username', width: 200 },
        { title: this.$t('label.voice.core.action'), dataIndex: 'eventtype', width: 240 },
        { title: this.$t('label.voice.core.detail'), dataIndex: 'description' }
      ],
      jobColumns: [
        { title: this.$t('label.voice.core.job.started'), dataIndex: 'started', width: 200 },
        { title: this.$t('label.voice.core.job.kind'), dataIndex: 'kind', width: 200 },
        { title: this.$t('label.voice.core.job.state'), dataIndex: 'state', width: 120 },
        { title: this.$t('label.voice.core.detail'), dataIndex: 'result' },
        { title: this.$t('label.voice.core.job.error'), dataIndex: 'error' }
      ]
    }
  },
  computed: {
    routeId () {
      const id = this.$route.params.id
      return id ? decodeURIComponent(id) : ''
    },
    record () {
      if (!this.routeId) return null
      return this.rows.find(r => String(r[this.rowKey]) === this.routeId) || null
    },
    missing () { return !!this.routeId && !this.record && !this.loading },
    recordTitle () { return this.record ? this.titleOf(this.record) : '' },
    visibleActions () { return this.actions.filter(a => canUse(a, this.record) && (!a.show || !this.record || a.show(this.record))) },
    listActions () { return this.visibleActions.filter(a => (a.scope || 'detail') !== 'detail') },
    detailActions () { return this.visibleActions.filter(a => ['detail', 'both'].includes(a.scope || 'detail')) },
    hiddenActions () {
      return this.actions.filter(a => (a.api || a.perm) && !canUse(a, this.record) && ['detail', 'both'].includes(a.scope || 'detail') && (!a.show || !this.record || a.show(this.record)))
    },
    domainOptions () {
      if (!this.domainFilter) return []
      const seen = new Map()
      this.rows.forEach(r => { if (r.domainid && !seen.has(r.domainid)) seen.set(r.domainid, r.domain || r.domainname || r.domainid) })
      const opts = [...seen].map(([value, label]) => ({ value, label })).sort((a, b) => String(a.label).localeCompare(String(b.label)))
      if (opts.length && this.rows.some(r => !r.domainid)) opts.push({ value: NONE, label: this.unassigned })
      return opts
    },
    filteredRows () {
      const q = this.search.trim().toLowerCase()
      return this.rows.filter(r => {
        if (this.domainValue === NONE ? !!r.domainid : (this.domainValue && r.domainid !== this.domainValue)) return false
        if (q && !this.searchFields.some(f => String(typeof f === 'function' ? f(r) : r[f] || '').toLowerCase().includes(q))) return false
        return this.filters.every(f => {
          const v = this.filterValues[f.key]
          return !v || f.test(r, v)
        })
      })
    }
  },
  watch: {
    routeId () { this.tab = 'details' },
    domainValue (d) { this.$emit('domain', d && d !== NONE ? d : '') },
    record (r, old) {
      if (r && (!old || r[this.rowKey] !== old[this.rowKey])) {
        this.loadHistory()
        this.loadJobs()
      }
    },
    tab (t) {
      if (t === 'history') this.loadHistory()
      if (t === 'jobs') this.loadJobs()
    }
  },
  mounted () {
    // re-list jobs every 15 seconds while one is Running or TimedOut (DESIGN 8.1)
    this.timer = setInterval(() => {
      if (this.record && this.jobsType && this.jobs.some(j => ['Running', 'TimedOut'].includes(j.state))) this.loadJobs()
    }, 15000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
    this.secret = null
  },
  methods: {
    labelOf (a, record) { return typeof a.label === 'function' ? a.label(record) : a.label },
    jobColor (s) { return { Running: 'blue', Completed: 'green', Failed: 'red', TimedOut: 'orange' }[s] },
    fmtTime: dateTime,
    loadHistory () {
      if (!this.record || !this.historyType) return
      this.historyLoading = true
      callAPI('listVoiceEvents', { resourcetype: this.historyType, resourceid: this.historyKey(this.record) })
        .then(json => { this.history = listOf(json, 'listVoiceEvents', 'voiceevent') })
        .catch(() => { this.history = [] })
        .finally(() => { this.historyLoading = false })
    },
    loadJobs () {
      if (!this.record || !this.jobsType) return
      this.jobsLoading = true
      callAPI('listVoiceJobs', { resourcetype: this.jobsType, resourceid: this.historyKey(this.record) })
        .then(json => { this.jobs = listOf(json, 'listVoiceJobs', 'voicejob') })
        .catch(() => { this.jobs = [] })
        .finally(() => { this.jobsLoading = false })
    },
    open (r) {
      this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r[this.rowKey]) })
    },
    back () {
      this.$router.push({ path: '/' + this.$route.meta.name })
    },
    runAction (a, record) {
      if (a.goto) { this.tab = a.goto; return }
      // an action with its own dialog (a wizard) opens it and reports back itself
      if (a.open) { a.open(record); return }
      const spec = typeof a.modal === 'function' ? a.modal(record) : a.modal
      this.modalAction = a
      this.modalRecord = record
      if (spec) {
        this.modalSpec = spec
      } else {
        this.finish(a, record, {})
      }
    },
    onModalOk (values) {
      this.finish(this.modalAction, this.modalRecord, values, true)
    },
    async finish (a, record, values, fromModal) {
      this.busy = true
      try {
        const res = (await (a.run ? a.run(record, values) : this.handler(a.key, record, values))) || {}
        if (fromModal) this.modalSpec = null
        if (res.secret) {
          this.secretTitle = res.secretTitle || 'SIP password'
          this.secretNote = res.secretNote || ''
          this.secretUser = res.secretUser || ''
          this.secretUrl = res.secretUrl || ''
          this.secret = res.secret
        }
        this.$message.success(res.message || this.labelOf(a, record))
        this.$emit('refresh')
        this.loadHistory()
        this.loadJobs()
        if (res.navigate) this.$router.push({ path: res.navigate })
        if (res.back) this.back()
      } catch (e) {
        // the dialog stays open so the input is not lost; the server's refusal text is shown as is
        this.$message.error((e && (e.response && e.response.headers && e.response.headers['x-description'])) || (e && e.message) || String(e))
      } finally {
        this.busy = false
      }
    },
    closeSecret () {
      this.secret = null
      this.secretUser = ''
      this.secretUrl = ''
    },
    copySecret () {
      this.copyText(this.secret)
    },
    copyText (t) {
      if (navigator.clipboard) navigator.clipboard.writeText(t)
      this.$message.success(this.$t('label.voice.core.copied'))
    },
    openUrl (u) {
      window.open(u, '_blank', 'noopener,noreferrer')
    }
  }
}
</script>

<style scoped>
.voice-frame { padding: 0; }
.vf-head :deep(.ant-card-body) { padding: 12px 24px; }
.vf-toolbar { display: flex; gap: 8px; margin-bottom: 16px; flex-wrap: wrap; align-items: center; }
.vf-toolbar .spacer { flex: 1; }
.vf-detail-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.vf-unassigned { color: rgba(0, 0, 0, 0.45); font-style: italic; }
.vf-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
</style>
