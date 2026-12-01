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
  <div class="voice-settings">
    <page-header :title="$t('label.voice.settings')" />
    <a-card :bordered="false" style="margin-top: 12px">
      <a-tabs v-model:activeKey="tab">
        <!-- Carrier providers -->
        <a-tab-pane key="providers" :tab="$t('label.voice.core.providers')">
          <div class="toolbar">
            <a-button type="primary" @click="openProvider"><plus-outlined /> {{ $t('label.voice.core.add.provider') }}</a-button>
            <a-button @click="loadProviders"><reload-outlined /> {{ $t('label.voice.core.refresh') }}</a-button>
          </div>
          <a-table
size="middle"
:loading="loading.providers"
:columns="providerColumns"
:data-source="providers"
row-key="id"
:pagination="false">
            <template #bodyCell="{ column, record, text }">
              <a-switch v-if="column.dataIndex === 'enabled'" :checked="record.enabled" @change="v => setEnabled(record, v)" />
              <template v-else-if="column.dataIndex === 'lastok'">{{ fmt(text) }}</template>
              <template v-else-if="column.key === 'actions'">
                <a-button size="small" @click="testProvider(record)">{{ $t('label.voice.core.test.provider') }}</a-button>
                <a-button size="small" danger style="margin-left: 8px" @click="removeProvider(record)"><delete-outlined /></a-button>
              </template>
            </template>
          </a-table>
          <p class="note">{{ $t('label.voice.core.password.writeonly') }}</p>
        </a-tab-pane>

        <!-- Assignments -->
        <a-tab-pane key="assignments" :tab="$t('label.voice.core.assignments')">
          <div class="toolbar">
            <a-select
v-model:value="assignType"
allow-clear
:placeholder="$t('label.voice.core.subject')"
:options="subjectTypes"
style="width: 180px"
@change="loadAssignments" />
            <a-button @click="loadAssignments"><reload-outlined /> {{ $t('label.voice.core.refresh') }}</a-button>
            <span class="spacer" />
            <a-button type="primary" @click="importVisible = true"><import-outlined /> {{ $t('label.voice.core.import') }}</a-button>
          </div>
          <a-table
size="middle"
:loading="loading.assignments"
:columns="assignmentColumns"
:data-source="assignments"
row-key="id"
:pagination="{ pageSize: 20 }">
            <template #bodyCell="{ column, record, text }">
              <template v-if="['validfrom', 'validto'].includes(column.dataIndex)">{{ fmt(text) }}</template>
              <template v-else-if="column.key === 'actions'">
                <a-button v-if="!record.validto && !record.voided" size="small" @click="endAssignment(record)">End</a-button>
                <a-button v-if="!record.voided" size="small" danger style="margin-left: 8px" @click="voidAssignment(record)">Void</a-button>
              </template>
            </template>
          </a-table>
        </a-tab-pane>

        <!-- Per-customer settings and limits -->
        <a-tab-pane key="customers" :tab="$t('label.voice.core.customers')">
          <a-select
            v-model:value="domainId"
            show-search
            option-filter-prop="label"
            :options="domains"
            :placeholder="$t('label.voice.core.choose.domain')"
            style="width: 420px; margin-bottom: 16px"
            @change="loadCustomer" />
          <a-spin :spinning="loading.customer">
            <a-form v-if="domainId" layout="vertical" class="customer-form">
              <a-form-item :label="$t('label.voice.core.voice.enabled')"><a-switch v-model:checked="form.enabled" /></a-form-item>
              <a-divider orientation="left">{{ $t('label.voice.core.selfservice') }}</a-divider>
              <a-form-item :label="$t('label.voice.core.ss.destinations')">
                <a-select v-model:value="form.destinations" mode="multiple" :options="destinationOptions" />
              </a-form-item>
              <a-form-item :label="$t('label.voice.core.pstn.countries')" :extra="$t('label.voice.core.pstn.countries.help')">
                <a-select v-model:value="form.countries" mode="multiple" show-search option-filter-prop="label" :options="countryOptions" />
              </a-form-item>
              <a-form-item :label="$t('label.voice.core.ss.trunk.edit')"><a-switch v-model:checked="form.trunkEdit" /></a-form-item>
              <a-form-item :label="$t('label.voice.core.ss.trunk.credentials')"><a-switch v-model:checked="form.trunkCredentials" /></a-form-item>
              <a-form-item :label="$t('label.voice.core.ss.phone.extension')"><a-switch v-model:checked="form.phoneExtension" /></a-form-item>
              <a-form-item :label="$t('label.voice.core.ss.ipnd.edit')"><a-switch v-model:checked="form.ipndEdit" /></a-form-item>
              <a-divider orientation="left">{{ $t('label.voice.core.limits') }}</a-divider>
              <a-table size="small" :pagination="false" row-key="type" :columns="limitColumns" :data-source="limits">
                <template #bodyCell="{ column, record }">
                  <a-input-number v-if="column.dataIndex === 'edit'" v-model:value="form.limits[record.type]" :min="-1" style="width: 120px" />
                  <a-tag v-else-if="column.dataIndex === 'source'">{{ record.source }}</a-tag>
                </template>
              </a-table>
              <a-divider orientation="left">{{ $t('label.voice.core.international.alert') }}</a-divider>
              <a-input-number v-model:value="form.international" :min="0" :step="10" style="width: 160px" />
              <div style="margin-top: 24px">
                <a-button type="primary" :loading="saving" @click="saveCustomer">{{ $t('label.voice.core.save') }}</a-button>
              </div>
            </a-form>
          </a-spin>
        </a-tab-pane>

        <!-- Sync -->
        <a-tab-pane key="sync" :tab="$t('label.voice.core.sync')">
          <div class="toolbar"><a-button @click="loadSync"><reload-outlined /> {{ $t('label.voice.core.refresh') }}</a-button></div>
          <a-table
size="middle"
:loading="loading.sync"
:columns="syncColumns"
:data-source="sync"
:row-key="r => r.stream + ':' + r.targetid"
:pagination="false">
            <template #bodyCell="{ column, record, text }">
              <template v-if="['lastrun', 'lastok'].includes(column.dataIndex)">{{ fmt(text) }}</template>
              <a-button v-else-if="column.key === 'actions'" size="small" @click="runSync(record)">{{ $t('label.voice.core.run.now') }}</a-button>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <action-modal :visible="!!modalSpec" :spec="modalSpec || {}" :busy="busy" @ok="onModalOk" @cancel="modalSpec = null" />

    <a-modal
:visible="importVisible"
:title="$t('label.voice.core.import')"
:width="760"
:footer="null"
:mask-closable="false"
@cancel="closeImport">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.voice.core.import.json')" extra="[{&quot;subject_type&quot;:&quot;trunk&quot;,&quot;subject_key&quot;:&quot;76778&quot;,&quot;domain&quot;:&quot;/Austin/&quot;,&quot;valid_from&quot;:&quot;2026-11-27T14:00:00Z&quot;,&quot;offering&quot;:&quot;Unlimited&quot;}]">
          <a-textarea v-model:value="importJson" :rows="8" style="font-family: monospace" />
        </a-form-item>
        <a-checkbox v-model:checked="importDry">{{ $t('label.voice.core.import.dryrun') }}</a-checkbox>
        <div style="margin: 12px 0">
          <a-button type="primary" :loading="busy" :disabled="!importJson" @click="runImport">{{ $t('label.voice.core.import.run') }}</a-button>
        </div>
      </a-form>
      <template v-if="importResult">
        <a-alert type="info" show-icon :message="$t('label.voice.core.import.result') + ': ' + importSummary" style="margin-bottom: 8px" />
        <a-table size="small" :pagination="false" :columns="importColumns" :data-source="importResult.rows || []" :row-key="(r, i) => i" />
      </template>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import PageHeader from './components/PageHeader.vue'
import ActionModal from './components/ActionModal.vue'
import { listOf, dateTime } from './util'
import { COUNTRIES, SELF_SERVICE_DESTINATIONS } from './constants'

const KEYS = {
  enabled: 'voice.enabled',
  destinations: 'voice.selfservice.destinations',
  countries: 'voice.selfservice.pstn.countries',
  trunkEdit: 'voice.selfservice.trunk.edit',
  trunkCredentials: 'voice.selfservice.trunk.credentials',
  phoneExtension: 'voice.selfservice.phone.extension',
  ipndEdit: 'voice.selfservice.ipnd.edit',
  international: 'voice.international.alert.amount'
}
const LIMIT_KEYS = { trunks: 'voice.limit.trunks', dids: 'voice.limit.dids', channels: 'voice.limit.channels', pbxs: 'voice.limit.pbxs', phones: 'voice.limit.phones' }

// Voice Settings (admin): carrier providers, dated assignments (with the dry-run import), the per-domain self-service switches, PSTN country
// whitelist, limits and the international alert threshold, and sync status. The per-domain values are the stock Domain settings
// (updateConfiguration domainid=...), so this page and the Domain Settings tab always agree.
export default {
  name: 'VoiceSettings',
  components: { PageHeader, ActionModal },
  data () {
    const t = (k) => this.$t(k)
    return {
      tab: 'providers',
      busy: false,
      saving: false,
      loading: { providers: false, assignments: false, customer: false, sync: false },
      providers: [],
      assignments: [],
      assignType: undefined,
      sync: [],
      domains: [],
      domainId: undefined,
      limits: [],
      form: { enabled: false, destinations: [], countries: [], trunkEdit: false, trunkCredentials: false, phoneExtension: false, ipndEdit: false, limits: {}, international: 100 },
      modalSpec: null,
      modalAction: null,
      modalRecord: null,
      importVisible: false,
      importJson: '',
      importDry: true,
      importResult: null,
      subjectTypes: ['trunk', 'did', 'dialplan', 'callflow', 'ipnd_location', 'pbx'].map(v => ({ value: v, label: v })),
      destinationOptions: SELF_SERVICE_DESTINATIONS.map(v => ({ value: v, label: v })),
      countryOptions: COUNTRIES.map(c => ({ value: c.code, label: c.name + ' (+' + c.prefix + ')' })),
      providerColumns: [
        { title: t('label.name'), dataIndex: 'name' },
        { title: t('label.voice.core.account.ref'), dataIndex: 'accountref' },
        { title: t('label.voice.core.netsip.account'), dataIndex: 'netsipaccount' },
        { title: t('label.voice.core.base.url'), dataIndex: 'baseurl' },
        { title: t('label.voice.core.username'), dataIndex: 'username' },
        { title: t('label.voice.core.enabled'), dataIndex: 'enabled' },
        { title: t('label.voice.core.last.ok'), dataIndex: 'lastok' },
        { title: t('label.voice.core.last.error'), dataIndex: 'lasterror', ellipsis: true },
        { title: '', key: 'actions' }
      ],
      assignmentColumns: [
        { title: t('label.voice.core.subject'), dataIndex: 'subjecttype' },
        { title: t('label.voice.core.subject.key'), dataIndex: 'subjectkey' },
        { title: t('label.voice.core.domain'), dataIndex: 'domain' },
        { title: t('label.voice.core.valid.from'), dataIndex: 'validfrom' },
        { title: t('label.voice.core.valid.to'), dataIndex: 'validto' },
        { title: '', key: 'actions' }
      ],
      limitColumns: [
        { title: '', dataIndex: 'type' },
        { title: t('label.voice.core.limit.used'), dataIndex: 'used' },
        { title: t('label.voice.core.limit.max'), dataIndex: 'edit' },
        { title: t('label.voice.core.limit.source'), dataIndex: 'source' }
      ],
      syncColumns: [
        { title: t('label.voice.core.stream'), dataIndex: 'stream' },
        { title: t('label.voice.core.target'), dataIndex: 'targetid' },
        { title: t('label.voice.core.last.run'), dataIndex: 'lastrun' },
        { title: t('label.voice.core.last.ok'), dataIndex: 'lastok' },
        { title: t('label.voice.core.failures'), dataIndex: 'consecutivefailures' },
        { title: t('label.voice.core.last.error'), dataIndex: 'lasterror', ellipsis: true },
        { title: '', key: 'actions' }
      ],
      importColumns: [
        { title: t('label.voice.core.subject'), dataIndex: 'subjecttype' },
        { title: t('label.voice.core.subject.key'), dataIndex: 'subjectkey' },
        { title: t('label.voice.core.domain'), dataIndex: 'domain' },
        { title: 'Outcome', dataIndex: 'outcome' },
        { title: t('label.voice.core.detail'), dataIndex: 'message' }
      ]
    }
  },
  computed: {
    importSummary () {
      const r = this.importResult
      return r ? [r.total + ' rows', r.create + ' create', r.conflict + ' conflict', r.unknowndomain + ' unknown domain', r.skipped + ' skipped'].join(', ') + (r.dryrun ? ' (dry run)' : '') : ''
    }
  },
  created () {
    this.loadProviders()
    this.loadAssignments()
    this.loadSync()
    callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
      this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
    })
  },
  methods: {
    fmt: dateTime,
    fail (e) {
      this.$message.error((e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e))
    },
    // ---- providers
    loadProviders () {
      this.loading.providers = true
      callAPI('listVoiceProviders').then(json => { this.providers = listOf(json, 'listVoiceProviders', 'voiceprovider') }).catch(this.fail).finally(() => { this.loading.providers = false })
    },
    openProvider () {
      this.modalAction = 'addProvider'
      this.modalSpec = {
        title: this.$t('label.voice.core.add.provider'),
        okText: this.$t('label.voice.core.add.provider'),
        fields: [
          { name: 'name', label: this.$t('label.name'), required: true, default: 'Over the Wire' },
          { name: 'accountref', label: this.$t('label.voice.core.account.ref'), required: true, placeholder: '237082' },
          { name: 'netsipaccount', label: this.$t('label.voice.core.netsip.account'), placeholder: '10624' },
          { name: 'baseurl', label: this.$t('label.voice.core.base.url'), default: 'https://portal.overthewire.com.au' },
          { name: 'username', label: this.$t('label.voice.core.username'), required: true },
          { name: 'password', label: this.$t('label.voice.core.password'), type: 'password', required: true, help: this.$t('label.voice.core.password.writeonly') }
        ]
      }
    },
    removeProvider (p) {
      this.modalAction = 'deleteProvider'
      this.modalRecord = p
      this.modalSpec = { title: 'Remove provider', danger: true, okText: 'Remove', text: 'Removing a provider stops every Voice sync that uses it.', typed: p.name }
    },
    setEnabled (p, v) {
      callAPI('updateVoiceProvider', { id: p.id, enabled: v }).then(() => this.loadProviders()).catch(e => { this.fail(e); this.loadProviders() })
    },
    testProvider (p) {
      callAPI('testVoiceProvider', { id: p.id }).then(json => {
        const r = json.testvoiceproviderresponse.voiceprovidertest
        if (r.ok) this.$message.success(r.message + (r.netsipaccount ? ' (NetSIP ' + r.netsipaccount + ')' : ''))
        else this.$message.error(r.message)
        this.loadProviders()
      }).catch(this.fail)
    },
    // ---- assignments
    loadAssignments () {
      this.loading.assignments = true
      callAPI('listVoiceAssignments', this.assignType ? { subjecttype: this.assignType } : {})
        .then(json => { this.assignments = listOf(json, 'listVoiceAssignments', 'voiceassignment') }).catch(this.fail).finally(() => { this.loading.assignments = false })
    },
    endAssignment (a) {
      callAPI('endVoiceAssignment', { id: a.id }).then(() => this.loadAssignments()).catch(this.fail)
    },
    voidAssignment (a) {
      this.modalAction = 'voidAssignment'
      this.modalRecord = a
      this.modalSpec = { title: 'Void assignment', danger: true, okText: 'Void', fields: [{ name: 'reason', label: 'Reason', required: true }], text: 'Refused once an applied billing run used this assignment.' }
    },
    runImport () {
      this.busy = true
      postAPI('importVoiceAssignments', { json: this.importJson, dryrun: this.importDry })
        .then(json => { this.importResult = json.importvoiceassignmentsresponse.voiceassignmentimport; if (!this.importDry) this.loadAssignments() })
        .catch(this.fail).finally(() => { this.busy = false })
    },
    closeImport () {
      this.importVisible = false
      this.importResult = null
    },
    // ---- modal results
    onModalOk (values) {
      const action = this.modalAction
      const rec = this.modalRecord
      let call
      if (action === 'addProvider') call = postAPI('addVoiceProvider', values)
      else if (action === 'deleteProvider') call = callAPI('deleteVoiceProvider', { id: rec.id })
      else call = callAPI('voidVoiceAssignment', { id: rec.id, reason: values.reason })
      this.busy = true
      call.then(() => {
        this.modalSpec = null
        this.loadProviders()
        this.loadAssignments()
      }).catch(this.fail).finally(() => { this.busy = false })
    },
    // ---- customers
    loadCustomer () {
      if (!this.domainId) return
      this.loading.customer = true
      Promise.all([
        callAPI('listConfigurations', { keyword: 'voice.', domainid: this.domainId, pagesize: 200 }),
        callAPI('listVoiceLimits', { domainid: this.domainId })
      ]).then(([cfg, lim]) => {
        const v = {}
        listOf(cfg, 'listConfigurations', 'configuration').forEach(c => { v[c.name] = c.value })
        const bool = k => v[k] === 'true'
        this.form = {
          enabled: bool(KEYS.enabled),
          destinations: (v[KEYS.destinations] || '').split(',').filter(x => x),
          countries: (v[KEYS.countries] || '').split(',').filter(x => x),
          trunkEdit: bool(KEYS.trunkEdit),
          trunkCredentials: bool(KEYS.trunkCredentials),
          phoneExtension: bool(KEYS.phoneExtension),
          ipndEdit: bool(KEYS.ipndEdit),
          limits: {},
          international: Number(v[KEYS.international] || 100)
        }
        this.limits = listOf(lim, 'listVoiceLimits', 'voicelimit').map(r => ({ ...r, edit: undefined }))
        this.limits.forEach(r => { this.form.limits[r.type] = Number(r.max) })
      }).catch(this.fail).finally(() => { this.loading.customer = false })
    },
    saveCustomer () {
      const sets = [
        [KEYS.enabled, this.form.enabled], [KEYS.destinations, this.form.destinations.join(',')], [KEYS.countries, this.form.countries.join(',')],
        [KEYS.trunkEdit, this.form.trunkEdit], [KEYS.trunkCredentials, this.form.trunkCredentials], [KEYS.phoneExtension, this.form.phoneExtension],
        [KEYS.ipndEdit, this.form.ipndEdit], [KEYS.international, String(this.form.international)],
        ...Object.keys(LIMIT_KEYS).map(t => [LIMIT_KEYS[t], String(this.form.limits[t] === undefined || this.form.limits[t] === null ? -1 : this.form.limits[t])])
      ]
      this.saving = true
      // one call per key, in order: a failure stops the run and the page shows the first refusal
      sets.reduce((p, [name, value]) => p.then(() => callAPI('updateConfiguration', { name, value: String(value), domainid: this.domainId })), Promise.resolve())
        .then(() => { this.$message.success(this.$t('label.voice.core.saved')); this.loadCustomer() })
        .catch(this.fail).finally(() => { this.saving = false })
    },
    // ---- sync
    loadSync () {
      this.loading.sync = true
      callAPI('listVoiceSyncStatus').then(json => { this.sync = listOf(json, 'listVoiceSyncStatus', 'voicesyncstatus') }).catch(this.fail).finally(() => { this.loading.sync = false })
    },
    runSync (r) {
      callAPI('runVoiceSync', { stream: r.stream }).then(() => { this.$message.success(r.stream); setTimeout(this.loadSync, 3000) }).catch(this.fail)
    }
  }
}
</script>

<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 16px; align-items: center; flex-wrap: wrap; }
.toolbar .spacer { flex: 1; }
.note { color: rgba(0, 0, 0, 0.55); margin-top: 8px; }
.customer-form { max-width: 720px; }
</style>
