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
  <div>
    <voice-frame
      ref="frame"
      :title="$t('label.voice.pbxs')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['name', 'domain', 'kind', 'version']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.name"
      :detail-rows="detailRows"
      :tabs="tabs"
      history-type="pbx"
      jobs-type="pbx"
      domain-filter
      @domain="d => limitDomain = d"
      @refresh="load">
      <template #list-top>
        <limit-notice ref="limits" :resources="['pbxs']" :domainid="limitDomain || null" @state="s => limitState = s" />
        <div class="create-bar">
          <a-tooltip v-if="canProvision" :title="limitState.full ? $t('label.voice.pbx.limit.reached') : ''">
            <a-button type="primary" :disabled="limitState.full" @click="openWizard"><plus-outlined /> {{ $t('label.voice.pbx.provision') }}</a-button>
          </a-tooltip>
        </div>
      </template>

      <template #cell="{ column, record, text }">
        <a v-if="column.dataIndex === 'name'" @click.stop="open(record)">{{ text }}</a>
        <template v-else-if="column.dataIndex === 'kind'">
          <a-tag :color="kindColor(text)">{{ kindLabel(text) }}</a-tag>
          <a-tag v-if="record.migrating" color="gold">{{ $t('label.voice.pbx.migrating') }}</a-tag>
          <a-tag v-if="record.watchdogminutes !== undefined && record.watchdogminutes !== null" color="orange">{{ $t('label.voice.pbx.setup.shutdown', { min: record.watchdogminutes }) }}</a-tag>
        </template>
        <template v-else-if="column.key === 'admin'">
          <a v-if="record.baseurl && canOpenAdmin" :href="record.baseurl" target="_blank" rel="noopener noreferrer" @click.stop>Open PBX admin</a>
        </template>
        <template v-else-if="column.dataIndex === 'trunksipuser'">{{ text || '—' }}</template>
        <template v-else-if="column.dataIndex === 'extensions'">{{ extText(record) }}</template>
        <a-badge v-else-if="column.dataIndex === 'health'" :status="healthBadge(text)" :text="text || 'unknown'" />
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-alert
          v-if="setupAlert(record)"
          :type="setupAlert(record).type"
          show-icon
          :message="setupAlert(record).message"
          :description="setupAlert(record).description"
          style="margin: 8px 0 12px; max-width: 900px" />
        <a-tag :color="kindColor(record.kind)">{{ kindLabel(record.kind) }}</a-tag>
        <a-badge :status="healthBadge(record.health)" :text="record.health || 'unknown'" />
      </template>

      <template #tab-extensions="{ record }">
        <a-table
          size="small"
          :pagination="false"
          row-key="number"
          :loading="extLoading"
          :data-source="extensions"
          :columns="[{ title: 'Number', dataIndex: 'number' }, { title: 'Name', dataIndex: 'name' }, { title: 'State', dataIndex: 'online' }, { title: 'Last seen', dataIndex: 'lastseen' }]">
          <template #bodyCell="{ column, text }">
            <a-badge v-if="column.dataIndex === 'online'" :status="text ? 'success' : 'default'" :text="text ? 'Registered' : 'Not registered'" />
            <template v-else-if="column.dataIndex === 'lastseen'">{{ text ? dateTime(text) : '' }}</template>
          </template>
          <template #emptyText>{{ record.hasapicredentials ? $t('label.voice.pbx.no.extensions') : $t('label.voice.pbx.no.api') }}</template>
        </a-table>
      </template>

      <template #tab-trunk="{ record }">
        <template v-if="record.trunksipuser">
          <a-descriptions bordered size="small" :column="1" :label-style="{ width: '240px' }">
            <a-descriptions-item label="SIP trunk"><a @click="$router.push('/voicetrunks/' + encodeURIComponent(record.trunksipuser))">{{ record.trunkalias || record.trunksipuser }} ({{ record.trunksipuser }})</a></a-descriptions-item>
            <a-descriptions-item label="Deskphones">{{ record.phones || 0 }} <a v-if="record.phones" @click="$router.push('/voicephones')">({{ $t('label.voice.pbx.open.phones') }})</a></a-descriptions-item>
          </a-descriptions>
        </template>
        <a-empty v-else :description="$t('label.voice.pbx.no.trunk')" />
      </template>
    </voice-frame>

    <a-modal
      :visible="wiz.visible"
      :title="$t('label.voice.pbx.provision')"
      :width="820"
      :mask-closable="false"
      :footer="null"
      @cancel="closeWizard">
      <a-steps :current="wiz.step" size="small" style="margin-bottom: 20px">
        <a-step v-for="s in steps" :key="s" :title="s" />
      </a-steps>

      <a-form layout="vertical">
        <template v-if="wiz.step === 0">
          <a-form-item :label="$t('label.voice.pbx.wiz.customer')" required>
            <a-select
v-model:value="wiz.domainid"
show-search
option-filter-prop="label"
:options="domains"
:loading="domainsLoading"
@change="onWizDomain" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.name')" required :extra="$t('label.voice.pbx.wiz.name.help')">
            <a-input v-model:value="wiz.name" />
          </a-form-item>
          <a-alert type="info" show-icon :message="$t('label.voice.pbx.wiz.teams')" />
        </template>

        <template v-else-if="wiz.step === 1">
          <a-form-item :label="$t('label.voice.pbx.wiz.zone')" required>
            <a-select v-model:value="wiz.zoneid" :options="zones" @change="onWizZone" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.template')" required :extra="$t('label.voice.pbx.wiz.template.help')">
            <a-select v-model:value="wiz.templateid" show-search option-filter-prop="label" :options="templates" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.offering')" required>
            <a-select v-model:value="wiz.serviceofferingid" show-search option-filter-prop="label" :options="serviceOfferings" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.network')" required :extra="$t('label.voice.pbx.wiz.network.help')">
            <a-select v-model:value="wiz.networkid" show-search option-filter-prop="label" :options="networks" />
          </a-form-item>
        </template>

        <template v-else-if="wiz.step === 2">
          <a-form-item :label="$t('label.voice.pbx.wiz.code')" required :extra="$t('label.voice.pbx.wiz.code.help')">
            <a-input-password v-model:value="wiz.activationcode" autocomplete="off" placeholder="XXXX-XXXX-XXXX-XXXX-XXXX" style="max-width: 380px" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.email')" required>
            <a-input v-model:value="wiz.adminemail" style="max-width: 380px" />
          </a-form-item>
          <a-alert type="info" show-icon :message="$t('label.voice.pbx.wiz.password.note')" />
          <a-alert type="warning" show-icon style="margin-top: 12px" :message="$t('label.voice.pbx.wiz.watchdog.note')" />
        </template>

        <template v-else-if="wiz.step === 3">
          <a-form-item :label="$t('label.voice.pbx.wiz.trunk')">
            <a-radio-group v-model:value="wiz.trunkMode">
              <a-radio value="new">{{ $t('label.voice.pbx.wiz.trunk.new') }}</a-radio>
              <a-radio value="existing">{{ $t('label.voice.pbx.wiz.trunk.existing') }}</a-radio>
              <a-radio value="none">{{ $t('label.voice.pbx.wiz.trunk.none') }}</a-radio>
            </a-radio-group>
          </a-form-item>
          <a-form-item v-if="wiz.trunkMode === 'existing'" :label="$t('label.voice.pbx.wiz.trunk.pick')" required>
            <a-select v-model:value="wiz.trunk" :options="domainTrunks" :placeholder="$t('label.voice.pbx.wiz.trunk.pick')" />
          </a-form-item>
          <template v-if="wiz.trunkMode === 'new'">
            <a-form-item :label="$t('label.voice.pbx.wiz.rate.card')" required>
              <a-select v-if="offerings.length" v-model:value="wiz.offering" show-search option-filter-prop="label" :options="offerings" />
              <a-input v-else v-model:value="wiz.offering" placeholder="Offering id (uuid)" />
            </a-form-item>
            <a-alert type="info" show-icon :message="$t('label.voice.pbx.wiz.trunk.note')" />
          </template>
        </template>

        <template v-else-if="wiz.step === 4">
          <a-form-item :label="$t('label.voice.pbx.wiz.numbers')" :extra="$t('label.voice.pbx.wiz.numbers.help')">
            <a-select v-model:value="wiz.dids" mode="multiple" show-search option-filter-prop="label" :options="domainNumbers" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.pbx.wiz.extensions')" :extra="$t('label.voice.pbx.wiz.extensions.help')">
            <a-textarea v-model:value="wiz.extensions" :rows="6" placeholder="101, Reception, reception@customer.example" />
          </a-form-item>
          <p class="sub">{{ parsedExtensions.length }} {{ $t('label.voice.pbx.extensions') }}</p>
          <a-alert v-if="extensionError" type="error" show-icon :message="extensionError" />
        </template>

        <template v-else-if="wiz.step === 5">
          <a-descriptions bordered size="small" :column="1" :label-style="{ width: '200px' }">
            <a-descriptions-item v-for="([k, v]) in summary" :key="k" :label="k">{{ v }}</a-descriptions-item>
          </a-descriptions>
          <a-alert v-if="wiz.error" type="error" show-icon :message="wiz.error" style="margin-top: 12px" />
        </template>

        <template v-else>
          <a-timeline>
            <a-timeline-item v-for="t in wiz.timeline" :key="t.key" :color="t.color">
              <loading-outlined v-if="t.color === 'blue'" /> {{ t.text }}
            </a-timeline-item>
          </a-timeline>
          <a-alert v-if="wiz.error" type="error" show-icon :message="wiz.error" :description="$t('label.voice.pbx.wiz.resume.help')" />
          <a-result v-if="wiz.done" status="success" :title="$t('label.voice.pbx.wiz.done')" :sub-title="wiz.name" />
        </template>
      </a-form>

      <div class="wizard-foot">
        <a-button v-if="wiz.step < 6" @click="closeWizard">{{ $t('label.cancel') }}</a-button>
        <a-button v-if="wiz.step > 0 && wiz.step < 6" @click="wiz.step--">{{ $t('label.back') }}</a-button>
        <a-button v-if="wiz.step < 5" type="primary" :disabled="!stepOk" @click="wiz.step++">{{ $t('label.next') }}</a-button>
        <a-button v-if="wiz.step === 5" type="primary" :loading="wiz.busy" @click="provision">{{ $t('label.voice.pbx.provision') }}</a-button>
        <a-button v-if="wiz.step === 6 && (wiz.done || wiz.error)" type="primary" @click="finishWizard">{{ wiz.pbxid ? $t('label.voice.pbx.wiz.open') : $t('label.close') }}</a-button>
      </div>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import VoiceFrame from './components/VoiceFrame.vue'
import LimitNotice from './components/LimitNotice.vue'
import { hasApi } from './access'
import { assignAction, tenantColumn, UNASSIGNED } from './tenant'
import { listOf, dateTime } from './util'

const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}
const emptyWizard = () => ({
  visible: false,
  step: 0,
  busy: false,
  error: '',
  done: false,
  pbxid: '',
  timeline: [],
  domainid: undefined,
  name: '',
  zoneid: undefined,
  templateid: undefined,
  serviceofferingid: undefined,
  networkid: undefined,
  activationcode: '',
  adminemail: '',
  trunkMode: 'new',
  trunk: undefined,
  offering: undefined,
  dids: [],
  extensions: ''
})
const KINDS = { yeastar_pse: ['Yeastar PSE', 'blue'], '3cx': ['3CX', 'purple'], ata: ['Grandstream ATA', 'default'], other: ['Other', 'default'] }
const IN_SETUP = ['pending', 'running', 'failed', 'stopped_by_watchdog']
// the wizard's progress timeline: what the job's own step names mean, in the order they happen
const STEP_TEXT = {
  'vm-ready': 'The VM starts and gets its address',
  'port-open': 'The PSE answers on its web port (certificate pinned)',
  'initial-setup': 'Activating the PSE with the activation code; the admin password is generated and stored encrypted',
  'api-ready': 'Waiting for the PSE to restart and the API to answer',
  'otw-trunk': 'Creating the SIP trunk at the carrier',
  trunk: 'Configuring the trunk on the PBX',
  'trunk-registration': 'Waiting for the trunk to register',
  'inbound-route': 'Inbound route for the numbers',
  'outbound-route': 'Outbound route',
  'route-numbers': 'Routing the numbers to the trunk at the carrier'
}

export default {
  name: 'VoicePbxs',
  components: { VoiceFrame, LimitNotice },
  data () {
    return {
      rows: [],
      loading: false,
      limitState: { full: false },
      limitDomain: '',
      extensions: [],
      extLoading: false,
      extFor: '',
      domains: [],
      domainsLoading: false,
      zones: [],
      templates: [],
      serviceOfferings: [],
      networks: [],
      offerings: [],
      domainTrunks: [],
      domainNumbers: [],
      wiz: emptyWizard(),
      pollTimer: null,
      filters: [
        { key: 'kind', label: 'Platform', options: Object.keys(KINDS).map(k => ({ value: k, label: KINDS[k][0] })), test: (r, v) => r.kind === v },
        { key: 'health', label: 'Health', options: ['ok', 'degraded', 'down', 'unknown'], test: (r, v) => r.health === v }
      ],
      tabs: [{ key: 'extensions', label: 'Extensions' }, { key: 'trunk', label: 'Trunk & deskphones' }],
      columns: [
        { title: 'Name', dataIndex: 'name', sorter: (a, b) => String(a.name).localeCompare(String(b.name)) },
        { title: 'Platform', dataIndex: 'kind' },
        tenantColumn('domain'),
        { title: 'Version', dataIndex: 'version' },
        { title: 'Trunk', dataIndex: 'trunksipuser' },
        { title: 'Extensions', dataIndex: 'extensions', align: 'right' },
        { title: 'Health', dataIndex: 'health' },
        { title: 'PBX admin', key: 'admin', dataIndex: 'baseurl' }
      ],
      actions: [
        {
          key: 'ata',
          label: 'ATA configuration',
          icon: 'api-outlined',
          scope: 'list',
          api: 'createVoiceAtaConfig',
          modal: () => ({
            title: 'Grandstream / ATA configuration sheet',
            okText: 'Create',
            width: 640,
            text: 'Uses an existing trunk of the customer or creates one from a rate card, optionally routes numbers to it, and shows the settings to enter on the device. The device itself is configured by hand.',
            fields: [
              { name: 'domainid', label: 'Customer', type: 'select', required: true, options: () => this.domains },
              { name: 'trunkid', label: 'Existing trunk (SIP user)', help: 'Leave empty to create a new trunk' },
              { name: 'offeringid', label: 'Rate card for a new trunk', type: 'select', options: () => this.offerings, show: v => !v.trunkid },
              { name: 'alias', label: 'Device name', help: 'Becomes the alias of a new trunk', show: v => !v.trunkid },
              { name: 'ipauth', label: 'Static public IP of the device (optional)', show: v => !v.trunkid },
              { name: 'numbers', label: 'Numbers to route to the device (comma separated)' }
            ]
          })
        },
        {
          key: 'test',
          label: 'Test connection',
          icon: 'reload-outlined',
          scope: 'detail',
          api: 'testVoicePbx',
          show: r => r.kind === 'yeastar_pse' && r.hasapicredentials
        },
        {
          key: 'openadmin',
          label: 'Open PBX admin',
          icon: 'link-outlined',
          scope: 'detail',
          api: 'revealVoicePbxAdminPassword',
          show: r => !!r.baseurl
        },
        {
          key: 'reveal',
          label: 'Reveal admin password',
          icon: 'eye-outlined',
          scope: 'detail',
          api: 'revealVoicePbxAdminPassword',
          show: r => r.hasadminpassword,
          modal: r => ({
            title: 'Reveal PSE admin password',
            okText: 'Reveal password',
            warning: 'Each reveal is recorded in this PBX\'s History with your user name and the time.',
            text: 'The admin password of ' + r.name + ' was generated by CloudStack and is stored encrypted. You can reveal it as many times as you need.'
          })
        },
        {
          key: 'resume',
          label: 'Resume setup',
          icon: 'sync-outlined',
          scope: 'detail',
          api: 'setupVoicePbx',
          show: r => r.kind === 'yeastar_pse' && IN_SETUP.includes(r.setupstate),
          modal: r => ({
            title: 'Resume setup of ' + r.name,
            okText: 'Resume',
            text: r.setupstate === 'stopped_by_watchdog'
              ? 'The VM was stopped by the setup-wizard watchdog. Start it in Compute > Instances first, then resume here.'
              : 'Finished steps are skipped. The activation code is needed only if the PSE has not been activated yet; it is used once and not stored.',
            fields: [
              { name: 'activationcode', label: 'Activation code', type: 'password', help: 'Leave empty when the PSE is already activated' },
              { name: 'adminemail', label: 'Administrator e-mail', help: 'Needed only until the PSE is activated' }
            ]
          })
        },
        {
          key: 'configure',
          label: 'Configure',
          icon: 'setting-outlined',
          scope: 'detail',
          api: 'configureVoicePbx',
          show: r => r.kind === 'yeastar_pse' && r.hasapicredentials && !IN_SETUP.includes(r.setupstate),
          modal: r => ({
            title: 'Configure ' + r.name,
            okText: 'Apply',
            width: 640,
            text: 'Adds what is missing; it never changes or deletes what is already on the PBX. A same-named trunk with different values is reported as a conflict.',
            fields: [
              { name: 'extensions', label: 'Extensions to add (one per line: number, name, e-mail)', type: 'textarea', rows: 5, placeholder: '101, Reception, reception@customer.example' },
              { name: 'dids', label: 'Numbers to route to this PBX (comma separated)', placeholder: '61862884915' },
              { name: 'defaultextension', label: 'Extension that rings for the numbers' },
              { name: 'trunksipuser', label: 'Use this existing trunk (SIP user)', default: '', help: 'Leave empty to use the trunk already recorded for this PBX' },
              { name: 'offeringid', label: 'Or create a trunk from this offering (id)' }
            ]
          })
        },
        {
          key: 'credentials',
          label: 'API credentials',
          icon: 'key-outlined',
          scope: 'detail',
          api: 'updateVoicePbx',
          modal: r => ({
            title: 'API credentials of ' + r.name,
            okText: 'Save',
            text: 'Enter the Client ID and Secret from Integrations > API on the PBX. They are stored encrypted and never shown again. Saving credentials ends the setup watch for a PBX still in setup.',
            fields: [
              { name: 'baseurl', label: 'API address', default: r.baseurl || '', placeholder: 'https://203.0.113.10:8088' },
              { name: 'tlssha256', label: 'Certificate SHA-256 (hex)', help: 'Leave empty to keep the pinned certificate' },
              { name: 'apiclientid', label: 'Client ID' },
              { name: 'apisecret', label: 'Client Secret', type: 'password' }
            ]
          })
        },
        {
          key: 'unregister',
          label: 'Unregister',
          icon: 'delete-outlined',
          danger: true,
          scope: 'detail',
          api: 'unregisterVoicePbx',
          modal: r => ({
            title: 'Unregister PBX',
            danger: true,
            okText: 'Unregister',
            warning: 'The PBX record, its token and its assignment are removed. The PBX and its VM are not touched.',
            typed: r.name
          })
        },
        assignAction({ subjectType: 'pbx', noun: 'PBX', keyOf: r => r.id, nameOf: r => r.name })
      ]
    }
  },
  computed: {
    canProvision () { return hasApi('setupVoicePbx') },
    canOpenAdmin () { return hasApi('revealVoicePbxAdminPassword') },
    parsedExtensions () {
      return String(this.wiz.extensions || '').split('\n').map(l => l.trim()).filter(Boolean).map(l => {
        const p = l.split(',').map(x => x.trim())
        return { number: p[0], name: p[1] || '', email: p[2] || '' }
      })
    },
    extensionError () {
      const seen = new Set()
      for (const e of this.parsedExtensions) {
        if (!/^\d{2,6}$/.test(e.number)) return 'Extension numbers are 2 to 6 digits: ' + e.number
        if (!e.name) return 'Extension ' + e.number + ' needs a name'
        if (seen.has(e.number)) return 'Extension ' + e.number + ' is listed twice'
        seen.add(e.number)
      }
      if (this.wiz.dids.length && !this.parsedExtensions.length) return 'The numbers need an extension to ring: add at least one'
      return ''
    },
    steps () { return ['Customer', 'Virtual machine', 'Activation', 'Trunk', 'Numbers & extensions', 'Review', 'Provisioning'] },
    stepOk () {
      const w = this.wiz
      if (w.step === 0) return !!w.domainid && !!String(w.name).trim()
      if (w.step === 1) return !!(w.zoneid && w.templateid && w.serviceofferingid && w.networkid)
      if (w.step === 2) return String(w.activationcode).replace(/[^A-Za-z0-9]/g, '').length >= 12 && /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(String(w.adminemail).trim())
      if (w.step === 3) return w.trunkMode === 'none' || (w.trunkMode === 'existing' ? !!w.trunk : !!w.offering)
      if (w.step === 4) return !this.extensionError
      return true
    },
    summary () {
      const w = this.wiz
      const code = String(w.activationcode)
      const label = (list, v) => ((list.find(x => x.value === v) || {}).label) || ''
      return [
        ['Customer', label(this.domains, w.domainid)],
        ['PBX name', w.name],
        ['Virtual machine', label(this.templates, w.templateid) + ' · ' + label(this.serviceOfferings, w.serviceofferingid) + ' · ' + label(this.networks, w.networkid)],
        ['Activation code', code.length > 8 ? code.slice(0, 4) + '-••••-••••-' + code.slice(-4) : '••••'],
        ['Administrator', w.adminemail],
        ['Trunk', { new: 'New, from the chosen rate card', existing: w.trunk, none: 'None for now' }[w.trunkMode]],
        ['Numbers', w.dids.length ? w.dids.join(', ') : 'none'],
        ['Extensions', this.parsedExtensions.length]
      ]
    }
  },
  created () {
    this.load()
    if (hasApi('createVoiceAtaConfig')) {
      this.loadDomains()
      this.loadOfferings()
    }
  },
  beforeUnmount () {
    clearTimeout(this.pollTimer)
    this.wiz.activationcode = ''
  },
  watch: {
    '$route.params.id' () { this.loadExtensions() },
    rows () { this.loadExtensions() }
  },
  methods: {
    dateTime,
    open (r) { this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r.id) }) },
    errorText (e) { return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e) },
    kindLabel (k) { return (KINDS[k] || [k])[0] },
    kindColor (k) { return (KINDS[k] || [k, 'default'])[1] },
    healthBadge (h) { return { ok: 'success', degraded: 'warning', down: 'error' }[h] || 'default' },
    extText (r) {
      if (r.extensions === undefined || r.extensions === null) return '—'
      return r.extensionsonline + ' / ' + r.extensions + (r.extensioncapacity ? ' of ' + r.extensioncapacity : '')
    },
    setupAlert (r) {
      if (r.kind !== 'yeastar_pse') return null
      const min = r.watchdogminutes
      if (r.setupstate === 'stopped_by_watchdog') {
        return { type: 'error', message: this.$t('label.voice.pbx.alert.stopped'), description: this.$t('label.voice.pbx.alert.stopped.text') }
      }
      if (IN_SETUP.includes(r.setupstate)) {
        const left = min === undefined || min === null ? '' : this.$t('label.voice.pbx.alert.minutes', { min })
        return { type: 'warning', message: this.$t('label.voice.pbx.alert.setup') + left, description: this.$t('label.voice.pbx.alert.setup.text') }
      }
      if (r.setupstate === 'completed') return { type: 'success', message: this.$t('label.voice.pbx.alert.done') }
      return null
    },
    detailRows (r) {
      const rows = [['Name', r.name], ['Platform', this.kindLabel(r.kind)], ['Tenant', r.domain || UNASSIGNED], ['Version', r.version || '—'], ['SIP trunk', r.trunksipuser || '—'],
        ['Extensions', this.extText(r)], ['Deskphones', r.phones || 0], ['Health', r.health || 'unknown'], ['Last poll', r.lastsync ? dateTime(r.lastsync) : '—']]
      if (r.vmid) rows.push(['CloudStack VM', r.vmid + (r.vmstate ? ' (' + r.vmstate + ')' : '')])
      if (r.baseurl) rows.push(['API address', r.baseurl])
      if (r.kind === 'yeastar_pse') {
        rows.push(['Admin username', r.adminusername || '—'])
        rows.push(['API credentials', r.hasapicredentials ? 'Stored (encrypted)' : 'None'])
        rows.push(['Admin password', r.hasadminpassword ? '•••••••• (stored encrypted; reveal it any number of times, each reveal is logged in History)' : 'Not generated by CloudStack'])
        rows.push(['Setup', r.setupstate === 'none' ? 'Registered, not provisioned here' : r.setupstate])
      }
      return rows
    },
    load () {
      this.loading = true
      return callAPI('listVoicePbxs', {})
        .then(json => { this.rows = listOf(json, 'listVoicePbxs', 'voicepbx') })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => {
          this.loading = false
          if (this.$refs.limits) this.$refs.limits.load()
        })
    },
    loadExtensions () {
      const id = this.$route.params.id ? decodeURIComponent(this.$route.params.id) : ''
      if (!id || id === this.extFor || !this.rows.find(r => r.id === id)) return
      this.extFor = id
      this.extLoading = true
      callAPI('listVoicePbxExtensions', { pbxid: id })
        .then(json => { this.extensions = listOf(json, 'listVoicePbxExtensions', 'voicepbxextension') })
        .catch(() => { this.extensions = [] })
        .finally(() => { this.extLoading = false })
    },
    // starts an async API and waits for queryAsyncJobResult; resolves with the job result, rejects with the error text
    runJob (command, params) {
      return postAPI(command, params).then(json => {
        const jobId = rootOf(json, command).jobid
        return new Promise((resolve, reject) => {
          const poll = () => {
            callAPI('queryAsyncJobResult', { jobid: jobId }).then(j => {
              const r = j.queryasyncjobresultresponse
              if (r.jobstatus === 0) { this.pollTimer = setTimeout(poll, 3000); return }
              if (r.jobstatus === 1) resolve(r.jobresult || {})
              else reject(new Error((r.jobresult && r.jobresult.errortext) || 'The job failed'))
            }).catch(reject)
          }
          poll()
        })
      })
    },
    configJson (v) {
      const lines = String(v.extensions || '').split('\n').map(l => l.trim()).filter(Boolean)
      const cfg = {
        extensions: lines.map(l => { const p = l.split(',').map(x => x.trim()); return { number: p[0], name: p[1] || '', email: p[2] || '' } }),
        dids: String(v.dids || '').split(/[,;\s]+/).filter(Boolean)
      }
      if (String(v.defaultextension || '').trim()) cfg.defaultExtension = String(v.defaultextension).trim()
      if (String(v.trunksipuser || '').trim()) cfg.trunkSipUser = String(v.trunksipuser).trim()
      if (String(v.offeringid || '').trim()) cfg.offeringId = String(v.offeringid).trim()
      return JSON.stringify(cfg)
    },
    async handler (key, r, v) {
      if (key === 'ata') {
        const params = {}
        ;['domainid', 'trunkid', 'offeringid', 'alias', 'ipauth', 'numbers'].forEach(k => { if (String(v[k] || '').trim()) params[k] = String(v[k]).trim() })
        const result = await this.runJob('createVoiceAtaConfig', params)
        const sheet = result.voiceataconfig || result
        return {
          message: 'ATA configuration ready',
          secret: sheet.password,
          secretTitle: 'SIP password for ' + (sheet.sipuser || 'the device'),
          secretNote: sheet.instructions || ('Server ' + sheet.sipserver + ', SIP user ' + sheet.sipuser)
        }
      }
      if (key === 'test') {
        const json = await postAPI('testVoicePbx', { id: r.id })
        const p = rootOf(json, 'testVoicePbx')
        return { message: 'Connected: firmware ' + (p.version || '?') + ', health ' + (p.health || '?') }
      }
      if (key === 'openadmin') {
        window.open(r.baseurl, '_blank', 'noopener,noreferrer')
        return { message: 'Opening ' + r.baseurl }
      }
      if (key === 'reveal') {
        const json = await postAPI('revealVoicePbxAdminPassword', { id: r.id })
        const root = rootOf(json, 'revealVoicePbxAdminPassword')
        const value = (root.voicesecret || root).value
        return {
          message: 'Password revealed (recorded in History)',
          secret: value,
          secretUser: r.adminusername || '',
          secretUrl: r.baseurl || '',
          secretTitle: 'Admin password for ' + r.name,
          secretNote: 'Generated and stored encrypted by CloudStack. This reveal was recorded in History; you can reveal it again at any time. It is cleared when you close this dialog.'
        }
      }
      if (key === 'resume') {
        const params = { id: r.id }
        if (v.activationcode) params.activationcode = v.activationcode
        if (v.adminemail) params.adminemail = v.adminemail
        const json = await postAPI('setupVoicePbx', params)
        return { message: rootOf(json, 'setupVoicePbx').message || 'Setup resumed; follow it in the Jobs tab' }
      }
      if (key === 'configure') {
        const result = await this.runJob('configureVoicePbx', { id: r.id, config: this.configJson(v) })
        return { message: (result.voicepbx || result).message || 'PBX configured' }
      }
      if (key === 'credentials') {
        const params = { id: r.id }
        ;['baseurl', 'tlssha256', 'apiclientid', 'apisecret'].forEach(k => { if (String(v[k] || '').trim()) params[k] = String(v[k]).trim() })
        await postAPI('updateVoicePbx', params)
        return { message: 'Saved' }
      }
      if (key === 'unregister') {
        await postAPI('unregisterVoicePbx', { id: r.id })
        return { message: 'PBX unregistered', back: true }
      }
    },

    // ---------------------------------------------------------------- Provision PBX wizard
    openWizard () {
      this.wiz = { ...emptyWizard(), visible: true }
      this.loadDomains()
      this.loadZones()
      this.loadOfferings()
    },
    closeWizard () {
      clearTimeout(this.pollTimer)
      this.wiz = emptyWizard()
    },
    finishWizard () {
      const id = this.wiz.pbxid
      this.closeWizard()
      this.load().then(() => { if (id) this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(id) }) })
    },
    loadDomains () {
      this.domainsLoading = true
      callAPI('listDomains', { listall: true, details: 'min' })
        .then(json => { this.domains = ((json.listdomainsresponse || {}).domain || []).map(d => ({ value: d.id, label: d.path || d.name })).sort((a, b) => a.label.localeCompare(b.label)) })
        .catch(() => { this.domains = [] })
        .finally(() => { this.domainsLoading = false })
    },
    loadZones () {
      callAPI('listZones', { available: true }).then(json => {
        this.zones = ((json.listzonesresponse || {}).zone || []).map(z => ({ value: z.id, label: z.name }))
        if (this.zones.length === 1) { this.wiz.zoneid = this.zones[0].value; this.onWizZone() }
      }).catch(() => { this.zones = [] })
      callAPI('listServiceOfferings', { listall: true }).then(json => {
        this.serviceOfferings = ((json.listserviceofferingsresponse || {}).serviceoffering || []).map(o => ({ value: o.id, label: o.name + ' (' + o.cpunumber + ' vCPU, ' + o.memory + ' MB)' }))
      }).catch(() => { this.serviceOfferings = [] })
    },
    onWizZone () {
      const zoneid = this.wiz.zoneid
      this.wiz.templateid = undefined
      this.wiz.networkid = undefined
      callAPI('listTemplates', { templatefilter: 'executable', zoneid, listall: true }).then(json => {
        const all = (json.listtemplatesresponse || {}).template || []
        // the Yeastar PSE templates; if none is named that way the administrator still sees every template
        const pse = all.filter(t => /yeastar|pse/i.test(t.name))
        this.templates = (pse.length ? pse : all).map(t => ({ value: t.id, label: t.name }))
      }).catch(() => { this.templates = [] })
      callAPI('listNetworks', { zoneid, listall: true }).then(json => {
        this.networks = ((json.listnetworksresponse || {}).network || []).map(n => ({ value: n.id, label: n.name + (n.vlan ? ' (VLAN ' + n.vlan + ')' : '') }))
      }).catch(() => { this.networks = [] })
    },
    loadOfferings () {
      if (!hasApi('listVoiceOfferings')) { this.offerings = []; return }
      callAPI('listVoiceOfferings', {}).then(json => {
        this.offerings = listOf(json, 'listVoiceOfferings', 'voiceoffering').filter(o => o.trunktype === 'sip' && String(o.state).toLowerCase() === 'active').map(o => ({ value: o.id, label: o.name }))
      }).catch(() => { this.offerings = [] })
    },
    onWizDomain () {
      const domainid = this.wiz.domainid
      this.wiz.trunk = undefined
      this.wiz.dids = []
      this.domainTrunks = []
      this.domainNumbers = []
      if (!domainid) return
      if (hasApi('listVoiceTrunks')) {
        callAPI('listVoiceTrunks', { domainid, type: 'sip' }).then(json => {
          if (this.wiz.domainid !== domainid) return
          this.domainTrunks = listOf(json, 'listVoiceTrunks', 'voicetrunk').filter(t => t.state !== 'Removed').map(t => ({ value: t.sipuser, label: t.sipuser + (t.alias ? ' — ' + t.alias : '') }))
        }).catch(() => {})
      }
      if (hasApi('listVoiceNumbers')) {
        callAPI('listVoiceNumbers', { domainid }).then(json => {
          if (this.wiz.domainid !== domainid) return
          this.domainNumbers = listOf(json, 'listVoiceNumbers', 'voicenumber').map(n => ({ value: n.number, label: n.number + (n.alias ? ' — ' + n.alias : '') }))
        }).catch(() => {})
      }
    },
    setTimeline (items) {
      this.wiz.timeline = items.map((t, i) => ({ key: i, text: t[0], color: t[1] }))
    },
    // 1. deploy the VM with the stock deployVirtualMachine; 2. setupVoicePbx (returns at once, the activation code stays in this request);
    // 3. follow the job's steps until it ends
    async provision () {
      const w = this.wiz
      w.busy = true
      w.error = ''
      w.step = 6
      const tl = []
      const show = (text, color) => {
        const last = tl[tl.length - 1]
        if (last && last[1] === 'blue') last[1] = 'green'
        tl.push([text, color || 'blue'])
        this.setTimeline(tl)
      }
      try {
        show('Creating the virtual machine')
        const vmJob = await this.runJob('deployVirtualMachine', { zoneid: w.zoneid, templateid: w.templateid, serviceofferingid: w.serviceofferingid, networkids: w.networkid, name: w.name.trim(), displayname: w.name.trim() })
        const vm = (vmJob.virtualmachine || {})
        if (!vm.id) throw new Error('The virtual machine was not created')
        show('Recording the PBX and starting setup')
        const cfg = { dids: w.dids, extensions: this.parsedExtensions, defaultExtension: this.parsedExtensions.length ? this.parsedExtensions[0].number : undefined }
        if (w.trunkMode === 'existing') cfg.trunkSipUser = w.trunk
        if (w.trunkMode === 'new') cfg.offeringId = w.offering
        const json = await postAPI('setupVoicePbx', { vmid: vm.id, name: w.name.trim(), domainid: w.domainid, activationcode: w.activationcode, adminemail: w.adminemail.trim(), config: JSON.stringify(cfg) })
        w.activationcode = ''
        const p = rootOf(json, 'setupVoicePbx')
        w.pbxid = p.id
        await this.followJob(p.id, p.voicejobid, tl)
        w.done = true
        tl.forEach(t => { t[1] = 'green' })
        this.setTimeline(tl)
      } catch (e) {
        w.activationcode = ''
        w.error = this.errorText(e)
        tl.forEach(t => { if (t[1] === 'blue') t[1] = 'red' })
        this.setTimeline(tl)
      } finally {
        w.busy = false
      }
    },
    followJob (pbxid, jobid, tl) {
      return new Promise((resolve, reject) => {
        const tick = () => {
          callAPI('listVoiceJobs', { resourcetype: 'pbx', resourceid: pbxid }).then(json => {
            const job = listOf(json, 'listVoiceJobs', 'voicejob').find(j => j.id === jobid)
            if (!job) { this.pollTimer = setTimeout(tick, 4000); return }
            let steps = []
            try { steps = JSON.parse(job.steps || '[]') } catch (e) { steps = [] }
            const seen = []
            steps.forEach(s => { const name = String(s.step).split(' ')[0]; const text = STEP_TEXT[name] || ('Extension / route: ' + s.step); if (!seen.includes(text)) seen.push(text) })
            tl.splice(2)
            seen.forEach(t => tl.push([t, 'green']))
            if (job.state === 'Running') tl.push(['Working…', 'blue'])
            this.setTimeline(tl)
            if (job.state === 'Completed') { resolve(job); return }
            if (job.state === 'Failed' || job.state === 'TimedOut') { reject(new Error(job.error || 'Setup failed')); return }
            this.pollTimer = setTimeout(tick, 4000)
          }).catch(reject)
        }
        tick()
      })
    }
  }
}
</script>

<style scoped>
.create-bar { margin-bottom: 12px; display: flex; gap: 8px; }
.wizard-foot { display: flex; gap: 8px; justify-content: flex-end; margin-top: 20px; }
.sub { color: rgba(0, 0, 0, 0.45); }
</style>
