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
      :title="$t('label.voice.trunks')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['alias', 'sipuser', 'callerid', 'teamsdomain', 'teamstenant', 'offering', 'domain', 'numbers']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="titleOf"
      :detail-rows="detailRows"
      :tabs="tabs"
      history-type="trunk"
      jobs-type="trunk"
      domain-filter
      @domain="d => limitDomain = d"
      @refresh="load">
      <template #list-top>
        <limit-notice ref="limits" :resources="['trunks', 'channels']" :domainid="limitDomain || null" @state="s => limitState = s" />
        <div v-if="createKinds.length" class="create-bar">
          <a-tooltip v-for="k in createKinds" :key="k.value" :title="limitFull ? 'The trunk or channel limit of your account is reached.' : ''">
            <a-button :type="k.value === 'sip' ? 'primary' : 'default'" :disabled="limitFull" @click="openWizard(k.value)">
              <template #icon><plus-outlined /></template>
              {{ k.button }}
            </a-button>
          </a-tooltip>
        </div>
      </template>

      <template #cell="{ column, record, text }">
        <a v-if="column.dataIndex === 'alias'" @click.stop="open(record)">{{ text || record.sipuser || record.teamsdomain || record.carrierid }}</a>
        <template v-else-if="column.dataIndex === 'type'">{{ typeLabel(text) }}</template>
        <template v-else-if="column.dataIndex === 'ident'">{{ identOf(record) }}</template>
        <template v-else-if="column.dataIndex === 'channellimit'">{{ text === null || text === undefined || text === '' ? 'unlimited' : text }}</template>
        <template v-else-if="column.dataIndex === 'regstate'">
          <template v-if="record.type === 'sip'">
            <a-badge :status="regBadge(text)" :text="regText(text)" />
            <div v-if="record.reguseragent" class="sub">{{ record.reguseragent }}</div>
          </template>
          <span v-else class="sub">n/a</span>
        </template>
        <a-badge v-else-if="column.dataIndex === 'state'" :status="stateBadge(text)" :text="text" />
        <template v-else-if="column.dataIndex === 'numbers'">{{ split(text).length }}</template>
        <template v-else-if="column.dataIndex === 'offering'">{{ text || '—' }}</template>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-tag>{{ typeLabel(record.type) }}</a-tag>
        <a-badge :status="stateBadge(record.state)" :text="record.state" />
        <template v-if="record.type === 'sip'">
          <span class="sub"> · </span>
          <a-badge :status="regBadge(record.regstate)" :text="regText(record.regstate) + (record.reguseragent ? ' — ' + record.reguseragent : '')" />
        </template>
      </template>

      <template #tab-numbers="{ record }">
        <a-table
          size="small"
          :pagination="false"
          row-key="number"
          :data-source="split(record.numbers).map(n => ({ number: n }))"
          :columns="[{ title: 'Number', dataIndex: 'number' }, { title: 'Alias', dataIndex: 'alias' }]">
          <template #bodyCell="{ column, record: d }">
            <template v-if="column.dataIndex === 'number'">
              <a v-if="numberIndex[d.number]" @click="$router.push('/voicenumbers/' + encodeURIComponent(numberIndex[d.number].id))">{{ d.number }}</a>
              <template v-else>{{ d.number }}</template>
            </template>
            <template v-else>{{ numberIndex[d.number] ? numberIndex[d.number].alias : '' }}</template>
          </template>
          <template #emptyText>No numbers route to this trunk.</template>
        </a-table>
      </template>

      <template #tab-registration="{ record }">
        <a-alert
          :type="record.regstate === 'registered' ? 'success' : (record.regstate === 'unregistered' ? 'warning' : 'info')"
          show-icon
          :message="regText(record.regstate)"
          :description="record.regstate === 'unregistered' ? 'No current registration. Trunks with IP authentication do not register.' : ''"
          style="margin-bottom: 12px" />
        <a-descriptions bordered size="small" :column="1" :label-style="{ width: '240px' }">
          <a-descriptions-item label="User agent">{{ record.reguseragent || '—' }}</a-descriptions-item>
          <a-descriptions-item label="Checked">{{ record.regchecked ? dateTime(record.regchecked) : '—' }}</a-descriptions-item>
          <a-descriptions-item label="Last seen">{{ record.lastseen ? dateTime(record.lastseen) : '—' }}</a-descriptions-item>
        </a-descriptions>
      </template>

      <template #tab-teams="{ record }">
        <template v-if="record.type === 'teams_dr'">
          <a-alert
            type="info"
            show-icon
            message="Microsoft Teams Direct Routing: steps in the customer's Microsoft 365 tenant"
            description="Pasting the TXT value and the 'Microsoft validated' confirmation are done in the OTW portal in v1."
            style="margin-bottom: 12px" />
          <ol class="steps">
            <li>In the Microsoft 365 admin centre (Settings → Domains) add the domain <code>{{ record.teamsdomain || '(not assigned yet)' }}</code>.</li>
            <li>Microsoft shows a TXT record value to prove ownership. Send it to your provider: it is entered in the OTW portal, which publishes it and confirms 'Microsoft validated'.</li>
            <li>Once the domain is verified, licence one user on that domain (any licence with Teams Phone, e.g. a temporary user <code>teams@{{ record.teamsdomain || 'domain' }}</code>) so Microsoft activates the domain.</li>
            <li>
              In Teams PowerShell connect the SBC:
              <pre class="ps">Connect-MicrosoftTeams
New-CsOnlinePSTNGateway -Fqdn {{ tdom(record) }} -SipSignalingPort 5061 -MaxConcurrentSessions {{ record.channellimit || 10 }} -Enabled $true
Set-CsOnlinePstnUsage -Identity Global -Usage @{Add="NetSIP"}
New-CsOnlineVoiceRoute -Identity "NetSIP" -NumberPattern ".*" -OnlinePstnGatewayList {{ tdom(record) }} -Priority 1 -OnlinePstnUsages "NetSIP"
New-CsOnlineVoiceRoutingPolicy "NetSIP" -OnlinePstnUsages "NetSIP"</pre>
            </li>
            <li>Assign the voice routing policy and a phone number to each Teams user (Grant-CsOnlineVoiceRoutingPolicy, Set-CsPhoneNumberAssignment), then route the numbers to this trunk on the Numbers page.</li>
          </ol>
          <p class="sub">Runs on SIP trunk {{ record.parentsipuser || '—' }}. Channels: {{ record.channellimit || '—' }} (at most 50).</p>
        </template>
        <template v-else-if="record.type === 'teams_oc'">
          <a-alert
            type="info"
            show-icon
            message="Microsoft Teams Operator Connect"
            style="margin-bottom: 12px" />
          <ol class="steps">
            <li>The customer's Teams administrator opens the Teams admin centre → Voice → Operators, chooses the operator and consents for tenant <code>{{ record.teamstenant || '—' }}</code>.</li>
            <li>Numbers are then put on the operator's user and resource dialplans by your provider.</li>
            <li>Emergency locations and number-to-user assignment are done in the Teams admin centre.</li>
          </ol>
        </template>
      </template>
    </voice-frame>

    <!-- Add trunk from an offering (DESIGN 8.3): domain + offering, trunk details, confirm -->
    <a-modal
      :visible="wizard.visible"
      :title="wizardTitle"
      :width="720"
      :mask-closable="false"
      :footer="null"
      @cancel="closeWizard">
      <a-steps :current="wizard.step" size="small" style="margin-bottom: 20px">
        <a-step title="Customer and offering" />
        <a-step title="Trunk details" />
        <a-step title="Confirm" />
      </a-steps>

      <a-form v-if="wizard.step === 0" layout="vertical">
        <a-form-item label="Customer (domain)" required>
          <a-select
            v-model:value="wizard.domainid"
            show-search
            option-filter-prop="label"
            :options="domains"
            :loading="domainsLoading"
            placeholder="Choose the customer's domain"
            @change="onWizardDomain" />
        </a-form-item>
        <a-form-item label="Voice offering" required :extra="offeringsMissing ? '' : 'Active offerings of trunk type ' + wizard.kind + '. The rate card, call plan and DID prices come from the offering.'">
          <template v-if="offeringsMissing">
            <a-alert type="warning" show-icon message="Offerings are not installed" description="Enter the offering id (uuid) given by your provider." style="margin-bottom: 8px" />
            <a-input v-model:value="wizard.offeringid" placeholder="Offering id (uuid)" />
          </template>
          <a-select
            v-else
            v-model:value="wizard.offeringid"
            show-search
            option-filter-prop="label"
            :options="offeringOptions"
            :loading="offeringsLoading"
            placeholder="Choose an offering" />
        </a-form-item>
        <a-descriptions v-if="pickedOffering" bordered size="small" :column="1" :label-style="{ width: '160px' }">
          <a-descriptions-item label="Offering">{{ pickedOffering.name }}</a-descriptions-item>
          <a-descriptions-item label="Description">{{ pickedOffering.displaytext || '—' }}</a-descriptions-item>
          <a-descriptions-item label="Trunk type">{{ typeLabel(pickedOffering.trunktype) }}</a-descriptions-item>
        </a-descriptions>
      </a-form>

      <a-form v-else-if="wizard.step === 1" layout="vertical">
        <template v-if="wizard.kind === 'sip'">
          <a-form-item label="Alias"><a-input v-model:value="wizard.alias" placeholder="e.g. Head office PBX" /></a-form-item>
          <a-form-item label="Caller ID" extra="E.164 number presented on outbound calls, e.g. 61861170508">
            <a-input v-model:value="wizard.callerid" placeholder="61861170508" />
          </a-form-item>
          <a-form-item label="IP authentication" extra="Comma-separated IP addresses. Leave empty to use password registration.">
            <a-input v-model:value="wizard.ipauth" placeholder="203.0.113.10" />
          </a-form-item>
          <a-form-item label="Allowed subnets" extra="Comma-separated CIDR subnets the trunk may be used from.">
            <a-input v-model:value="wizard.subnets" placeholder="203.0.113.0/24" />
          </a-form-item>
          <a-form-item label="Geo-IP allow" extra="Comma-separated ISO country codes, e.g. AU,NZ">
            <a-input v-model:value="wizard.geoip" placeholder="AU" />
          </a-form-item>
          <a-form-item label="Channel limit" :extra="channelHelp">
            <a-input-number v-model:value="wizard.channels" :min="0" style="width: 160px" />
          </a-form-item>
        </template>
        <template v-else-if="wizard.kind === 'teams_dr'">
          <a-form-item label="SIP trunk" required extra="Direct Routing sits on an existing SIP trunk of this customer.">
            <a-select
              v-model:value="wizard.siptrunk"
              :options="domainSipTrunks.map(t => ({ value: t.sipuser, label: t.sipuser + (t.alias ? ' — ' + t.alias : '') }))"
              placeholder="Choose a SIP trunk" />
          </a-form-item>
          <a-form-item label="Channels" required :extra="'At most 50. ' + channelHelp">
            <a-input-number v-model:value="wizard.channels" :min="1" :max="50" style="width: 160px" />
          </a-form-item>
          <a-form-item label="Alias"><a-input v-model:value="wizard.alias" placeholder="e.g. Teams" /></a-form-item>
        </template>
        <template v-else>
          <a-form-item label="Microsoft tenant domain" required extra="The customer's tenant, e.g. contoso.onmicrosoft.com">
            <a-input v-model:value="wizard.tenant" placeholder="contoso.onmicrosoft.com" />
          </a-form-item>
        </template>
        <a-alert v-if="channelError" type="error" show-icon :message="channelError" />
      </a-form>

      <div v-else>
        <a-descriptions bordered size="small" :column="1" :label-style="{ width: '200px' }">
          <a-descriptions-item v-for="([k, v]) in wizardSummary" :key="k" :label="k">{{ v }}</a-descriptions-item>
        </a-descriptions>
        <a-alert
          v-if="wizard.kind === 'sip'"
          type="info"
          show-icon
          message="The SIP password is shown once after the trunk is created. You can reveal it again later from the trunk page (each reveal is recorded)."
          style="margin-top: 12px" />
      </div>

      <div class="wizard-foot">
        <a-button @click="closeWizard">Cancel</a-button>
        <a-button v-if="wizard.step > 0" @click="wizard.step--">Back</a-button>
        <a-button v-if="wizard.step < 2" type="primary" :disabled="!stepOk" @click="wizard.step++">Next</a-button>
        <a-button v-else type="primary" :loading="creating" @click="create">Create</a-button>
      </div>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import store from '@/store'
import VoiceFrame from './components/VoiceFrame.vue'
import LimitNotice from './components/LimitNotice.vue'
import { hasApi } from './access'
import { assignAction, isVoiceAdmin, tenantColumn, UNASSIGNED } from './tenant'
import { listOf, dateTime } from './util'

const split = (s) => String(s || '').split(',').map(x => x.trim()).filter(Boolean)
const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}
const done = (json, cmd, key, text) => {
  const root = rootOf(json, cmd)
  const obj = (key && root[key]) || root
  const dry = obj.dryrun || root.dryrun
  return { obj, dry: !!dry, message: dry ? 'Dry run: ' + (obj.message || root.message || 'nothing was sent to the carrier') : text }
}
const TYPES = [
  { value: 'sip', label: 'SIP', button: 'Add SIP trunk', api: 'addVoiceTrunk' },
  { value: 'teams_dr', label: 'Teams Direct Routing', button: 'Add Teams Direct Routing', api: 'addVoiceTeamsDirectRouting' },
  { value: 'teams_oc', label: 'Teams Operator Connect', button: 'Add Teams Operator Connect', api: 'addVoiceTeamsOperatorConnect' }
]
const TRISTATE = [{ value: '', label: 'Unchanged' }, { value: 'true', label: 'On' }, { value: 'false', label: 'Off' }]
const emptyWizard = () => ({ visible: false, kind: 'sip', step: 0, domainid: undefined, offeringid: undefined, alias: '', callerid: '', subnets: '', ipauth: '', geoip: 'AU', channels: 10, siptrunk: undefined, tenant: '' })

export default {
  name: 'VoiceTrunks',
  components: { VoiceFrame, LimitNotice },
  data () {
    return {
      rows: [],
      loading: false,
      limitState: { full: false, limits: [] },
      limitDomain: '',
      numberIndex: {},
      numbersDomain: null,
      domains: [],
      domainsLoading: false,
      offerings: [],
      offeringsLoading: false,
      offeringsMissing: false,
      domainSipTrunks: [],
      creating: false,
      wizard: emptyWizard(),
      filters: [
        { key: 'type', label: 'Type', options: TYPES.map(t => ({ value: t.value, label: t.label })), test: (r, v) => r.type === v },
        { key: 'reg', label: 'Registration', options: [{ value: 'registered', label: 'Registered' }, { value: 'unregistered', label: 'Not registered' }, { value: 'unknown', label: 'Unknown' }], test: (r, v) => r.type === 'sip' && r.regstate === v }
      ],
      actions: [
        {
          key: 'edit',
          label: 'Edit',
          icon: 'edit-outlined',
          scope: 'detail',
          api: 'updateVoiceTrunk',
          show: r => r.type === 'sip',
          perm: r => !!(r && r.canedit),
          modal: r => ({
            title: 'Edit SIP trunk ' + this.titleOf(r),
            width: 640,
            okText: 'Save',
            fields: [
              { name: 'alias', label: 'Alias', default: r.alias || '' },
              { name: 'callerid', label: 'Caller ID', default: r.callerid || '', placeholder: '61861170508' },
              { name: 'ipauth', label: 'IP authentication', default: r.ipauth || '', help: 'Comma-separated IP addresses; empty = password registration' },
              { name: 'subnets', label: 'Allowed subnets', default: r.subnets || '', help: 'Comma-separated CIDR subnets' },
              { name: 'geoip', label: 'Geo-IP allow', default: r.geoip || '', help: 'Comma-separated ISO country codes, e.g. AU,NZ' },
              { name: 'channels', label: 'Channel limit (0 = no limit)', type: 'number', min: 0, default: r.channellimit === null || r.channellimit === undefined ? 0 : Number(r.channellimit) },
              { name: 'cidprivacy', label: 'Caller ID privacy', type: 'select', options: TRISTATE, default: '' },
              { name: 'cidmask', label: 'Caller ID masking', type: 'select', options: TRISTATE, default: '' }
            ]
          })
        },
        {
          key: 'channels',
          label: 'Change channels',
          icon: 'edit-outlined',
          scope: 'detail',
          api: 'updateVoiceTeamsChannels',
          show: r => r.type === 'teams_dr',
          perm: r => !!(r && r.canedit),
          modal: r => ({
            title: 'Teams Direct Routing channels',
            okText: 'Save',
            text: 'The number of concurrent calls on ' + this.titleOf(r) + '. At most 50; counted against your channel limit.',
            fields: [{ name: 'channels', label: 'Channels', type: 'number', min: 1, max: 50, required: true, default: Number(r.channellimit) || 1 }]
          })
        },
        {
          key: 'offering',
          label: 'Change offering',
          icon: 'swap-outlined',
          scope: 'detail',
          api: 'changeVoiceTrunkOffering',
          show: r => r.type === 'sip' || r.type === 'teams_dr' || r.type === 'teams_oc',
          modal: r => ({
            title: 'Change offering of ' + this.titleOf(r),
            okText: 'Change offering',
            warning: 'Unbilled calls from the effective time are re-rated on the new offering. Calls already billed are not changed.',
            text: 'Current offering: ' + (r.offering || 'none') + '.',
            fields: [
              { name: 'offeringid', label: 'New offering', type: 'select', required: true, options: this.offerings.filter(o => o.trunktype === r.type && String(o.state || '').toLowerCase() === 'active').map(o => ({ value: o.id, label: o.name })) },
              { name: 'reason', label: 'Reason', type: 'text' }
            ]
          })
        },
        {
          key: 'rotate',
          label: 'Rotate password',
          icon: 'key-outlined',
          scope: 'detail',
          api: 'rotateVoiceTrunkPassword',
          show: r => r.type === 'sip',
          perm: r => !!(r && r.cancredentials),
          modal: r => ({
            title: 'Rotate SIP password',
            okText: 'Rotate password',
            warning: 'A PBX that registers with the old password loses service until it is updated with the new one.',
            text: 'A new password is set for ' + this.titleOf(r) + ' at the carrier and shown once. You can reveal it again later.'
          })
        },
        {
          key: 'reveal',
          label: 'Reveal password',
          icon: 'eye-outlined',
          scope: 'detail',
          api: 'revealVoiceTrunkPassword',
          show: r => r.type === 'sip',
          perm: r => !!(r && r.cancredentials),
          modal: r => ({
            title: 'Reveal SIP password',
            okText: 'Reveal password',
            warning: 'Each reveal is recorded in this trunk\'s History with your user name and the time.',
            text: 'The password of ' + this.titleOf(r) + ' is fetched from the carrier when you confirm; CloudStack does not store it. You can reveal it as often as you need.'
          })
        },
        {
          key: 'cancelteams',
          label: 'Cancel Direct Routing',
          icon: 'stop-outlined',
          danger: true,
          scope: 'detail',
          api: 'cancelVoiceTeamsDirectRouting',
          show: r => r.type === 'teams_dr',
          modal: r => ({
            title: 'Cancel Teams Direct Routing',
            danger: true,
            okText: 'Cancel Direct Routing',
            warning: 'Cancelling is immediate and cannot be undone. Teams calls through ' + (r.teamsdomain || 'this trunk') + ' stop working.',
            typed: r.teamsdomain || r.carrierid
          })
        },
        {
          key: 'delete',
          label: 'Delete',
          icon: 'delete-outlined',
          danger: true,
          scope: 'detail',
          api: 'deleteVoiceTrunk',
          show: r => r.type === 'sip',
          modal: r => ({
            title: 'Delete SIP trunk',
            danger: true,
            okText: 'Delete trunk',
            warning: (split(r.numbers).length ? split(r.numbers).length + ' number(s) still route to this trunk and will stop working. ' : '') + 'This cannot be undone.',
            typed: r.sipuser || r.carrierid
          })
        },
        assignAction({ subjectType: 'trunk', noun: 'trunk', keyOf: r => r.sipuser || r.carrierid })
      ]
    }
  },
  computed: {
    userDomain () { return (store.getters.userInfo || {}).domainid },
    // admins always see the owner (blank = Unassigned); a tenant sees it only when its rows span several domains
    showDomain () { return isVoiceAdmin() || this.rows.some(r => r.domainid && r.domainid !== this.userDomain) },
    columns () {
      const cols = [
        { title: 'Alias', dataIndex: 'alias', sorter: (a, b) => String(a.alias || '').localeCompare(String(b.alias || '')) },
        { title: 'Type', dataIndex: 'type' },
        { title: 'SIP user / Teams', dataIndex: 'ident' },
        { title: 'Caller ID', dataIndex: 'callerid' },
        { title: 'Channels', dataIndex: 'channellimit' },
        { title: 'Numbers', dataIndex: 'numbers' },
        { title: 'Offering', dataIndex: 'offering' },
        { title: 'Registration', dataIndex: 'regstate' },
        { title: 'State', dataIndex: 'state' }
      ]
      if (this.showDomain) cols.push(tenantColumn('domain'))
      return cols
    },
    routeId () { return this.$route.params.id ? decodeURIComponent(this.$route.params.id) : '' },
    current () { return this.rows.find(r => r.id === this.routeId) || null },
    tabs () {
      const t = [{ key: 'numbers', label: this.$t('label.voice.numbers.tab.trunk.numbers') }]
      const r = this.current
      if (!r || r.type === 'sip') t.push({ key: 'registration', label: this.$t('label.voice.numbers.tab.registration') })
      if (r && r.type !== 'sip') t.push({ key: 'teams', label: this.$t('label.voice.numbers.tab.teams') })
      return t
    },
    createKinds () { return TYPES.filter(t => hasApi(t.api)) },
    limitFull () { return !!this.limitState.full },
    channelLimit () { return (this.limitState.limits || []).find(l => l.type === 'channels') || null },
    channelHelp () {
      const l = this.channelLimit
      return l && l.max >= 0 ? 'Channels used: ' + l.used + ' of ' + l.max + '.' : 'Checked against the customer\'s channel limit when the trunk is created.'
    },
    channelError () {
      const l = this.channelLimit
      // the limit notice reads the caller's own domain; an admin creating for another domain is checked by the server
      if (!l || l.max < 0 || this.wizard.domainid !== this.userDomain || this.wizard.kind === 'teams_oc') return ''
      return l.used + Number(this.wizard.channels || 0) > l.max ? 'Only ' + Math.max(0, l.max - l.used) + ' channel(s) left under your channel limit.' : ''
    },
    wizardTitle () { return (TYPES.find(t => t.value === this.wizard.kind) || TYPES[0]).button },
    offeringOptions () {
      return this.offerings
        .filter(o => o.trunktype === this.wizard.kind && String(o.state || '').toLowerCase() === 'active')
        .map(o => ({ value: o.id, label: o.name + (o.displaytext && o.displaytext !== o.name ? ' — ' + o.displaytext : '') }))
    },
    pickedOffering () { return this.offeringsMissing ? null : this.offerings.find(o => o.id === this.wizard.offeringid) || null },
    stepOk () {
      const w = this.wizard
      if (w.step === 0) return !!w.domainid && !!(w.offeringid && String(w.offeringid).trim())
      if (w.kind === 'teams_dr') return !!w.siptrunk && w.channels >= 1 && w.channels <= 50 && !this.channelError
      if (w.kind === 'teams_oc') return !!String(w.tenant || '').trim()
      return !this.channelError
    },
    wizardSummary () {
      const w = this.wizard
      const dom = (this.domains.find(d => d.value === w.domainid) || {}).label || w.domainid
      const off = this.pickedOffering ? this.pickedOffering.name : w.offeringid
      const rows = [['Type', this.typeLabel(w.kind)], ['Customer (domain)', dom], ['Offering', off]]
      if (w.kind === 'sip') {
        rows.push(['Alias', w.alias || '—'], ['Caller ID', w.callerid || '—'], ['IP authentication', w.ipauth || 'password registration'],
          ['Allowed subnets', w.subnets || '—'], ['Geo-IP allow', w.geoip || '—'], ['Channel limit', w.channels ? w.channels : 'no limit'])
      } else if (w.kind === 'teams_dr') {
        rows.push(['SIP trunk', w.siptrunk], ['Channels', w.channels], ['Alias', w.alias || '—'])
      } else {
        rows.push(['Tenant', w.tenant])
      }
      return rows
    }
  },
  watch: {
    current (r) { if (r) this.loadNumbers(r.domainid) }
  },
  created () {
    this.load()
    this.loadOfferings()
  },
  beforeUnmount () {
    this.wizard = emptyWizard()
  },
  methods: {
    split,
    dateTime,
    open (r) { this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r.id) }) },
    tdom (r) { return r.teamsdomain || '<teams domain>' },
    typeLabel (t) { return (TYPES.find(x => x.value === t) || { label: t || '—' }).label },
    identOf (r) { return r.type === 'sip' ? r.sipuser : (r.type === 'teams_dr' ? r.teamsdomain || r.carrierid : r.teamstenant || r.carrierid) },
    titleOf (r) { return (r.alias || this.typeLabel(r.type)) + ' (' + (this.identOf(r) || r.carrierid || r.id) + ')' },
    regBadge (s) { return { registered: 'success', unregistered: 'warning' }[s] || 'default' },
    regText (s) { return { registered: 'Registered', unregistered: 'Not registered' }[s] || 'Registration unknown' },
    stateBadge (s) { return { Active: 'success', PreActive: 'processing', Removed: 'default' }[s] || 'default' },
    load () {
      this.loading = true
      return callAPI('listVoiceTrunks', {})
        .then(json => { this.rows = listOf(json, 'listVoiceTrunks', 'voicetrunk') })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => {
          this.loading = false
          if (this.$refs.limits) this.$refs.limits.load()
        })
    },
    loadNumbers (domainid) {
      if (!hasApi('listVoiceNumbers') || this.numbersDomain === domainid) return
      this.numbersDomain = domainid
      callAPI('listVoiceNumbers', domainid ? { domainid } : {})
        .then(json => { this.numberIndex = Object.fromEntries(listOf(json, 'listVoiceNumbers', 'voicenumber').map(n => [n.number, n])) })
        .catch(() => { this.numberIndex = {} })
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    openWizard (kind) {
      this.wizard = { ...emptyWizard(), visible: true, kind, domainid: this.userDomain, channels: 10 }
      this.loadDomains()
      this.loadOfferings()
      this.onWizardDomain()
    },
    closeWizard () {
      this.wizard = emptyWizard()
    },
    loadDomains () {
      this.domainsLoading = true
      callAPI('listDomains', { listall: true, details: 'min' })
        .then(json => {
          const list = ((json.listdomainsresponse || {}).domain || []).map(d => ({ value: d.id, label: d.path || d.name }))
          this.domains = list.sort((a, b) => a.label.localeCompare(b.label))
        })
        .catch(() => {
          const u = store.getters.userInfo || {}
          this.domains = u.domainid ? [{ value: u.domainid, label: u.domain || u.domainid }] : []
        })
        .finally(() => { this.domainsLoading = false })
    },
    loadOfferings () {
      if (!hasApi('listVoiceOfferings')) { this.offeringsMissing = true; return }
      this.offeringsLoading = true
      callAPI('listVoiceOfferings', {})
        .then(json => {
          this.offerings = listOf(json, 'listVoiceOfferings', 'voiceoffering')
          this.offeringsMissing = false
        })
        .catch(() => { this.offerings = []; this.offeringsMissing = true })
        .finally(() => { this.offeringsLoading = false })
    },
    onWizardDomain () {
      this.wizard.siptrunk = undefined
      const domainid = this.wizard.domainid
      this.domainSipTrunks = this.rows.filter(t => t.type === 'sip' && t.domainid === domainid && t.state !== 'Removed')
      if (!domainid) return
      callAPI('listVoiceTrunks', { domainid, type: 'sip' })
        .then(json => {
          if (this.wizard.domainid !== domainid) return
          this.domainSipTrunks = listOf(json, 'listVoiceTrunks', 'voicetrunk').filter(t => t.state !== 'Removed')
        })
        .catch(() => {})
    },
    create () {
      const w = this.wizard
      const values = { kind: w.kind, domainid: w.domainid, offeringid: String(w.offeringid).trim() }
      if (w.kind === 'sip') {
        Object.assign(values, { alias: w.alias, callerid: w.callerid, subnets: w.subnets, ipauth: w.ipauth, geoip: w.geoip })
        if (w.channels) values.channels = w.channels
      } else if (w.kind === 'teams_dr') {
        Object.assign(values, { siptrunk: w.siptrunk, channels: w.channels, alias: w.alias })
      } else {
        values.tenant = String(w.tenant).trim()
      }
      this.$refs.frame.finish({ key: 'create', label: 'Trunk created' }, null, values)
    },
    clean (o) {
      return Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined && v !== null && String(v).trim() !== '').map(([k, v]) => [k, typeof v === 'string' ? v.trim() : v]))
    },
    async createTrunk (v) {
      this.creating = true
      try {
        const kind = v.kind
        const params = { ...v }
        delete params.kind
        if (kind === 'sip') {
          const json = await postAPI('addVoiceTrunk', this.clean(params))
          const res = done(json, 'addVoiceTrunk', 'voicetrunksecret', 'SIP trunk created')
          this.wizard = emptyWizard()
          const out = { message: res.message, navigate: res.obj.id ? '/' + this.$route.meta.name + '/' + encodeURIComponent(res.obj.id) : null }
          if (res.obj.password) {
            Object.assign(out, {
              secret: res.obj.password,
              secretTitle: 'SIP password for ' + (res.obj.alias || res.obj.sipuser),
              secretNote: 'SIP user ' + res.obj.sipuser + '. Copy it now: it is not stored by CloudStack. You can reveal it again later from the trunk page; each reveal is recorded in History.'
            })
          }
          return out
        }
        const cmd = kind === 'teams_dr' ? 'addVoiceTeamsDirectRouting' : 'addVoiceTeamsOperatorConnect'
        const json = await postAPI(cmd, this.clean(params))
        const res = done(json, cmd, 'voicetrunk', kind === 'teams_dr' ? 'Teams Direct Routing ordered. Follow the Teams setup steps on the trunk page.' : 'Teams Operator Connect ordered')
        this.wizard = emptyWizard()
        return { message: res.message, navigate: res.obj.id ? '/' + this.$route.meta.name + '/' + encodeURIComponent(res.obj.id) : null }
      } finally {
        this.creating = false
      }
    },
    secretOf (json, cmd, r, verb) {
      const res = done(json, cmd, 'voicetrunksecret', verb)
      if (!res.obj.password) return { message: res.message }
      return {
        message: res.message,
        secret: res.obj.password,
        secretTitle: 'SIP password for ' + this.titleOf(r),
        secretNote: 'SIP user ' + (res.obj.sipuser || r.sipuser) + '. Not stored by CloudStack; it is cleared when you close this dialog. You can reveal it again at any time; each reveal is recorded in History.'
      }
    },
    async handler (key, r, v) {
      if (key === 'create') return this.createTrunk(v)
      if (key === 'edit') {
        const params = { id: r.id, alias: v.alias, callerid: v.callerid, subnets: v.subnets, ipauth: v.ipauth, geoip: v.geoip, channels: v.channels || 0 }
        if (v.cidprivacy) params.cidprivacy = v.cidprivacy
        if (v.cidmask) params.cidmask = v.cidmask
        const json = await postAPI('updateVoiceTrunk', params)
        return { message: done(json, 'updateVoiceTrunk', 'voicetrunk', 'Trunk saved').message }
      }
      if (key === 'channels') {
        const json = await postAPI('updateVoiceTeamsChannels', { id: r.id, channels: v.channels })
        return { message: done(json, 'updateVoiceTeamsChannels', 'voicetrunk', 'Channels changed').message }
      }
      if (key === 'offering') {
        const json = await postAPI('changeVoiceTrunkOffering', { trunkids: r.id, offeringid: v.offeringid, reason: v.reason || '' })
        return { message: done(json, 'changeVoiceTrunkOffering', null, 'Offering changed').message }
      }
      if (key === 'rotate') {
        const json = await postAPI('rotateVoiceTrunkPassword', { id: r.id })
        return this.secretOf(json, 'rotateVoiceTrunkPassword', r, 'Password rotated')
      }
      if (key === 'reveal') {
        const json = await postAPI('revealVoiceTrunkPassword', { id: r.id })
        return this.secretOf(json, 'revealVoiceTrunkPassword', r, 'Password revealed (recorded in History)')
      }
      if (key === 'cancelteams') {
        const json = await postAPI('cancelVoiceTeamsDirectRouting', { id: r.id })
        return { message: done(json, 'cancelVoiceTeamsDirectRouting', null, 'Teams Direct Routing cancelled').message, back: true }
      }
      if (key === 'delete') {
        const json = await postAPI('deleteVoiceTrunk', { id: r.id })
        return { message: done(json, 'deleteVoiceTrunk', null, 'Trunk deleted').message, back: true }
      }
      throw new Error('Unknown action ' + key)
    },
    detailRows (r) {
      const rows = [['Type', this.typeLabel(r.type)], ['Alias', r.alias || '—']]
      if (r.type === 'sip') {
        rows.push(
          ['SIP user', r.sipuser || '—'],
          ['SIP password', r.cancredentials ? '•••••••• (use Reveal password; each reveal is recorded in History)' : '••••••••'],
          ['Caller ID', r.callerid || '—'],
          ['IP authentication', r.ipauth || 'password registration'],
          ['Allowed subnets', r.subnets || '—'],
          ['Geo-IP allow', r.geoip || '—']
        )
      } else if (r.type === 'teams_dr') {
        rows.push(['Teams domain', r.teamsdomain || '—'], ['SIP trunk', r.parentsipuser || '—'])
      } else {
        rows.push(['Microsoft tenant', r.teamstenant || '—'])
      }
      rows.push(
        ['Channel limit', r.channellimit === null || r.channellimit === undefined || r.channellimit === '' ? 'no limit' : r.channellimit],
        ['Offering', r.offering || '—'],
        ['State', r.state],
        ['Numbers on this trunk', split(r.numbers).length],
        ['Carrier id', r.carrierid || '—']
      )
      if (this.showDomain) rows.push(['Tenant', r.domain || UNASSIGNED])
      return rows
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.create-bar { display: flex; gap: 8px; flex-wrap: wrap; justify-content: flex-end; margin-bottom: 12px; }
.wizard-foot { display: flex; justify-content: flex-end; gap: 8px; margin-top: 20px; }
.steps li { margin-bottom: 8px; }
.ps { background: #f5f5f5; padding: 8px 12px; border-radius: 4px; font-size: 12px; white-space: pre-wrap; margin-top: 6px; }
</style>
