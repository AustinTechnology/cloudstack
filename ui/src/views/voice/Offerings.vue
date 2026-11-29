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
      :title="$t('label.voice.offerings')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['name', 'displaytext']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.name"
      :detail-rows="() => []"
      :tabs="[{ key: 'trunks', label: $t('label.voice.rating.history') }]"
      history-type="offering"
      @refresh="load">
      <template #list-top>
        <a-alert type="info" show-icon :message="$t('label.voice.rating.info')" style="margin-bottom: 12px" />
        <div style="margin-bottom: 12px; display: flex; gap: 8px">
          <a-button v-if="can('createVoiceOffering')" type="primary" @click="openWizard(null, false)"><plus-outlined /> {{ $t('label.voice.rating.create') }}</a-button>
          <a-button v-if="can('testVoiceRating')" @click="openTester(null)"><play-circle-outlined /> {{ $t('label.voice.rating.test') }}</a-button>
        </div>
      </template>

      <template #cell="{ column, record, text }">
        <a v-if="column.dataIndex === 'name'" @click.stop="$router.push('/voiceofferings/' + record.id)">{{ text }}</a>
        <a-tag v-else-if="column.dataIndex === 'trunktype'" :color="text === 'sip' ? 'blue' : 'geekblue'">{{ typeLabel(text) }}</a-tag>
        <template v-else-if="column.dataIndex === 'plantype'">{{ planText(record) }}</template>
        <template v-else-if="column.dataIndex === 'domains'">{{ record.domains && record.domains.length ? record.domains.length + ' domain(s)' : $t('label.voice.rating.all.domains') }}</template>
        <a-tag v-else-if="column.dataIndex === 'state'" :color="text === 'active' ? 'green' : 'default'">{{ text }}</a-tag>
        <a-tag v-else-if="column.dataIndex === 'used'" :color="record.used ? 'orange' : 'default'">{{ record.used ? $t('label.voice.rating.in.use') : $t('label.voice.rating.draft') }}</a-tag>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-tag :color="record.trunktype === 'sip' ? 'blue' : 'geekblue'">{{ typeLabel(record.trunktype) }}</a-tag>
        <a-tag :color="record.state === 'active' ? 'green' : 'default'">{{ record.state }}</a-tag>
        <span class="sub">{{ record.displaytext }}</span>
        <div style="margin-top: 8px; display: flex; gap: 8px">
          <a-button v-if="can('updateVoiceOffering')" @click="openWizard(record, false)"><edit-outlined /> {{ $t('label.voice.rating.edit') }}</a-button>
          <a-button v-if="can('createVoiceOffering')" @click="openWizard(record, true)"><copy-outlined /> {{ $t('label.voice.rating.copy') }}</a-button>
          <a-button v-if="can('testVoiceRating')" @click="openTester(record)"><play-circle-outlined /> {{ $t('label.voice.rating.test') }}</a-button>
        </div>
        <a-alert v-if="record.used" type="warning" show-icon :message="$t('label.voice.rating.read.only')" style="margin-top: 8px" />
      </template>

      <template #tab-details="{ record }">
        <a-descriptions bordered size="small" :column="1" :label-style="{ width: '240px' }" style="margin-bottom: 16px">
          <a-descriptions-item :label="$t('label.voice.rating.plan')">{{ planText(record) }}<span v-if="record.plantype !== 'payg'" class="sub">covers {{ record.plancategories }} (outbound)</span></a-descriptions-item>
          <a-descriptions-item :label="$t('label.voice.rating.domains')">{{ record.domains && record.domains.length ? record.domains.map(d => d.name).join(', ') : $t('label.voice.rating.all.domains') }}</a-descriptions-item>
          <a-descriptions-item :label="$t('label.voice.rating.trunks')">{{ record.trunks }}</a-descriptions-item>
        </a-descriptions>
        <h4>{{ $t('label.voice.rating.rates') }} ({{ $t('label.voice.rating.ex.gst') }})</h4>
        <a-table
size="small"
:pagination="false"
row-key="category"
:data-source="rateRows(record)"
:columns="rateColumns"
style="margin-bottom: 16px" />
        <h4>{{ $t('label.voice.rating.did.prices') }} ({{ $t('label.voice.rating.ex.gst') }})</h4>
        <a-table
          size="small"
          :pagination="false"
          row-key="didtype"
          :data-source="didRows(record)"
          :columns="[{ title: 'DID type', dataIndex: 'label' }, { title: '$ / month', dataIndex: 'price', align: 'right' }]"
          style="max-width: 520px" />
      </template>

      <template #tab-trunks="{ record }">
        <a-table
          size="small"
          :pagination="false"
          row-key="trunkid"
          :data-source="trunkHistory[record.id] || []"
          :columns="[{ title: 'Trunk', dataIndex: 'trunkid' }, { title: 'From', dataIndex: 'validfrom' }, { title: 'To', dataIndex: 'validto' }, { title: 'Reason', dataIndex: 'reason' }]">
          <template #bodyCell="{ column, text }">
            <template v-if="['validfrom', 'validto'].includes(column.dataIndex)">{{ fmt(text) }}</template>
          </template>
          <template #emptyText>No trunk has used this offering.</template>
        </a-table>
      </template>
    </voice-frame>

    <!-- create / edit / copy -->
    <a-modal
      v-model:visible="wizard"
      :title="wizardTitle"
      width="980px"
      :footer="null"
      :mask-closable="false"
      destroy-on-close>
      <a-steps :current="ws" size="small" style="margin-bottom: 20px">
        <a-step v-for="s in steps" :key="s.key" :title="s.title" />
      </a-steps>
      <a-form layout="vertical">
        <template v-if="step === 'basics'">
          <a-form-item :label="$t('label.voice.rating.name')" required><a-input v-model:value="form.name" placeholder="PAYG" /></a-form-item>
          <a-form-item :label="$t('label.voice.rating.display.text')"><a-textarea v-model:value="form.displaytext" :rows="2" /></a-form-item>
          <a-form-item v-if="!limited" :label="$t('label.voice.rating.trunk.type')" extra="Teams Direct Routing and Operator Connect are offerings like any other: a trunk of that type is created from them.">
            <a-radio-group v-model:value="form.trunktype" button-style="solid">
              <a-radio-button v-for="t in trunkTypes" :key="t.value" :value="t.value">{{ t.label }}</a-radio-button>
            </a-radio-group>
          </a-form-item>
          <a-form-item :label="$t('label.voice.rating.domains')" extra="Leave empty to offer it to every domain. A restricted offering only appears when adding a trunk for those domains and their children.">
            <a-select
              v-model:value="form.domains"
              mode="multiple"
              show-search
              option-filter-prop="label"
              :options="domains"
              :placeholder="$t('label.voice.rating.all.domains')" />
          </a-form-item>
        </template>

        <template v-if="step === 'rates'">
          <a-form-item :label="$t('label.voice.rating.plan')">
            <a-radio-group v-model:value="form.plantype">
              <a-radio value="payg">Pay as you go: every call charged</a-radio>
              <a-radio value="unlimited">Unlimited: covered outbound calls are free</a-radio>
              <a-radio value="allowance">Allowance: included minutes, then the rates below</a-radio>
            </a-radio-group>
          </a-form-item>
          <a-form-item v-if="form.plantype === 'allowance'" label="Included minutes per trunk per Halo period" extra="Metered in seconds and pooled across the covered categories. A call that crosses the boundary is split.">
            <a-input-number v-model:value="form.allowanceminutes" :min="1" :step="50" style="width: 160px" />
          </a-form-item>
          <a-form-item v-if="form.plantype !== 'payg'" label="Outbound categories the plan covers">
            <a-checkbox-group v-model:value="form.plancategories" :options="categories.map(c => ({ value: c.key, label: c.label }))" />
          </a-form-item>
          <a-alert
            type="info"
            show-icon
            style="margin-bottom: 12px"
            message="Priced per minute, charged per second. For each category choose fixed Rates (flagfall on answered calls, inbound and outbound $/min) or a Markup multiplier on OTW's cost ex GST. International is markup only." />
          <a-table
            size="small"
            :pagination="false"
            row-key="key"
            :data-source="categories"
            :columns="[{ title: $t('label.voice.rating.category'), dataIndex: 'label', width: 170 }, { title: $t('label.voice.rating.mode'), dataIndex: 'mode', width: 210 }, { title: 'Values (ex GST)', dataIndex: 'vals' }]">
            <template #bodyCell="{ column, record: c }">
              <template v-if="column.dataIndex === 'mode'">
                <a-radio-group v-model:value="form.rates[c.key].mode" size="small" button-style="solid">
                  <a-radio-button value="rate" :disabled="c.key === 'international'">Rates</a-radio-button>
                  <a-radio-button value="markup">Markup</a-radio-button>
                </a-radio-group>
              </template>
              <template v-else-if="column.dataIndex === 'vals'">
                <div v-if="form.rates[c.key].mode === 'rate'" class="vals">
                  <span class="grp"><span class="lbl">{{ $t('label.voice.rating.flagfall') }} $</span>
                    <a-input-number
v-model:value="form.rates[c.key].flagfall"
:min="0"
:step="0.01"
:precision="4"
size="small"
style="width: 90px" /></span>
                  <span class="grp"><span class="lbl">{{ $t('label.voice.rating.inbound') }}</span>
                    <a-input-number
v-model:value="form.rates[c.key].inbound"
:min="0"
:step="0.001"
:precision="4"
size="small"
style="width: 90px" /></span>
                  <span class="grp"><span class="lbl">{{ $t('label.voice.rating.outbound') }}</span>
                    <a-input-number
v-model:value="form.rates[c.key].outbound"
:min="0"
:step="0.001"
:precision="4"
size="small"
style="width: 90px" /></span>
                </div>
                <div v-else class="vals">
                  <span class="lbl">Carrier cost ex GST ×</span>
                  <a-input-number
v-model:value="form.rates[c.key].markup"
:min="0"
:step="0.05"
:precision="2"
size="small"
style="width: 90px" />
                  <span class="sub">a call that costs OTW $1.00 ex GST is charged ${{ (form.rates[c.key].markup || 0).toFixed(2) }}</span>
                </div>
              </template>
            </template>
          </a-table>
        </template>

        <template v-if="step === 'dids'">
          <h4>{{ $t('label.voice.rating.did.prices') }}: $ per number or block per Halo period, ex GST</h4>
          <a-row :gutter="16">
            <a-col v-for="d in didTypes" :key="d.key" :span="8">
              <a-form-item :label="d.label"><a-input-number v-model:value="form.didprices[d.key]" :min="0" :step="0.05" :precision="2" style="width: 100%" /></a-form-item>
            </a-col>
          </a-row>
          <p class="sub">Leave a type empty to offer no price for it (mobile DIDs are not offered). Included-DID bundles stay in Halo.</p>
        </template>

        <template v-if="step === 'review'">
          <a-descriptions bordered size="small" :column="1" :label-style="{ width: '200px' }" style="margin-bottom: 12px">
            <a-descriptions-item :label="$t('label.voice.rating.name')">{{ form.name }}</a-descriptions-item>
            <a-descriptions-item :label="$t('label.voice.rating.trunk.type')">{{ typeLabel(form.trunktype) }}</a-descriptions-item>
            <a-descriptions-item :label="$t('label.voice.rating.domains')">{{ form.domains.length ? form.domains.map(domainName).join(', ') : $t('label.voice.rating.all.domains') }}</a-descriptions-item>
            <a-descriptions-item :label="$t('label.voice.rating.plan')">{{ planText({ plantype: form.plantype, allowanceminutes: form.allowanceminutes }) }}</a-descriptions-item>
          </a-descriptions>
          <a-table size="small" :pagination="false" row-key="category" :data-source="formRateRows" :columns="rateColumns" />
          <a-alert
            v-if="!limited"
            type="warning"
            show-icon
            style="margin-top: 12px"
            message="The rates stay editable only until a trunk first uses this offering. After that, change prices by copying it." />
        </template>
      </a-form>
      <div style="margin-top: 20px; display: flex; gap: 8px; justify-content: flex-end">
        <a-button v-if="ws > 0" @click="ws--">{{ $t('label.voice.rating.back') }}</a-button>
        <a-button @click="wizard = false">{{ $t('label.cancel') }}</a-button>
        <a-button v-if="ws < steps.length - 1" type="primary" :disabled="!stepOk" @click="ws++">{{ $t('label.voice.rating.next') }}</a-button>
        <a-button v-else type="primary" :loading="saving" :disabled="!stepOk" @click="save">{{ $t('label.voice.rating.save') }}</a-button>
      </div>
    </a-modal>

    <!-- the CDR tester -->
    <a-modal v-model:visible="tester" :title="$t('label.voice.rating.test.title')" width="1100px" :footer="null" destroy-on-close>
      <p class="sub">{{ $t('label.voice.rating.test.help') }}</p>
      <a-form layout="vertical">
        <a-form-item :label="$t('label.voice.rating.offering')">
          <a-select v-model:value="testOffering" :options="rows.map(r => ({ value: r.id, label: r.name + ' (' + r.trunktype + ')' }))" style="width: 360px" />
        </a-form-item>
        <a-form-item>
          <a-textarea v-model:value="testLines" :rows="6" placeholder="Call ID,Date Time,Source,Destination,Duration,State,Direction,Rateplan,Price,..." style="font-family: monospace" />
        </a-form-item>
        <a-button type="primary" :loading="testing" :disabled="!testOffering || !testLines.trim()" @click="runTest">{{ $t('label.voice.rating.test.run') }}</a-button>
      </a-form>
      <a-table
v-if="testRows.length"
size="small"
:pagination="false"
row-key="line"
:data-source="testRows"
:columns="testColumns"
style="margin-top: 16px"
:scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <a-tag v-if="column.dataIndex === 'category'" :color="['uncategorised'].includes(text) ? 'red' : (['excluded', 'emergency'].includes(text) ? 'default' : 'blue')">{{ text }}</a-tag>
          <template v-else-if="column.dataIndex === 'chargeex'">{{ record.error || record.rateerror ? (record.error || record.rateerror) : money(text) }}</template>
        </template>
      </a-table>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import VoiceFrame from './components/VoiceFrame.vue'
import { hasApi } from './access'
import { listOf, dateTime } from './util'

const CATEGORIES = [
  { key: 'national', label: 'National landline' },
  { key: 'mobile', label: 'Mobile' },
  { key: '13', label: '13' },
  { key: '1300', label: '1300' },
  { key: '1800', label: '1800' },
  { key: 'operator', label: 'Operator Services' },
  { key: 'international', label: 'International' }
]
const DID_TYPES = [
  { key: 'fnn', label: 'FNN (single geographic number)' },
  { key: 'fnn_10', label: 'FNN block of 10' },
  { key: 'fnn_100', label: 'FNN block of 100' },
  { key: '13', label: '13' },
  { key: '1300', label: '1300' },
  { key: '1800', label: '1800' },
  { key: 'mobile', label: 'Mobile' }
]
const TRUNK_TYPES = [
  { value: 'sip', label: 'SIP trunk' },
  { value: 'teams_dr', label: 'Teams Direct Routing' },
  { value: 'teams_oc', label: 'Teams Operator Connect' }
]

function blankForm () {
  const rates = {}
  CATEGORIES.forEach(c => { rates[c.key] = c.key === 'international' || c.key === 'operator' ? { mode: 'markup', flagfall: 0, inbound: 0, outbound: 0, markup: c.key === 'international' ? 2 : 1 } : { mode: 'rate', flagfall: 0, inbound: 0, outbound: 0, markup: null } })
  return { id: null, source: null, name: '', displaytext: '', trunktype: 'sip', domains: [], plantype: 'payg', plancategories: ['national', 'mobile'], allowanceminutes: null, rates, didprices: {} }
}

export default {
  name: 'VoiceOfferings',
  components: { VoiceFrame },
  data () {
    return {
      rows: [],
      loading: false,
      domains: [],
      trunkHistory: {},
      categories: CATEGORIES,
      didTypes: DID_TYPES,
      trunkTypes: TRUNK_TYPES,
      wizard: false,
      ws: 0,
      editing: null,
      form: blankForm(),
      saving: false,
      tester: false,
      testOffering: null,
      testLines: '',
      testRows: [],
      testing: false,
      rateColumns: [
        { title: this.$t('label.voice.rating.category'), dataIndex: 'label' },
        { title: this.$t('label.voice.rating.mode'), dataIndex: 'mode' },
        { title: this.$t('label.voice.rating.flagfall'), dataIndex: 'flagfall', align: 'right' },
        { title: this.$t('label.voice.rating.inbound'), dataIndex: 'inbound', align: 'right' },
        { title: this.$t('label.voice.rating.outbound'), dataIndex: 'outbound', align: 'right' },
        { title: this.$t('label.voice.rating.markup'), dataIndex: 'markup', align: 'right' }
      ],
      testColumns: [
        { title: '#', dataIndex: 'line', width: 50 },
        { title: 'Date Time', dataIndex: 'datetime' },
        { title: 'Dir', dataIndex: 'direction' },
        { title: 'Destination', dataIndex: 'destination' },
        { title: 'Secs', dataIndex: 'durationseconds', align: 'right' },
        { title: 'Rateplan', dataIndex: 'rateplan' },
        { title: 'OTW cost ex', dataIndex: 'costex', align: 'right' },
        { title: this.$t('label.voice.rating.category'), dataIndex: 'category' },
        { title: 'Offering', dataIndex: 'offering' },
        { title: 'Plan secs', dataIndex: 'planseconds', align: 'right' },
        { title: 'Charge ex GST', dataIndex: 'chargeex', align: 'right' }
      ],
      columns: [
        { title: this.$t('label.voice.rating.name'), dataIndex: 'name', sorter: (a, b) => a.name.localeCompare(b.name) },
        { title: this.$t('label.voice.rating.trunk.type'), dataIndex: 'trunktype' },
        { title: this.$t('label.voice.rating.plan'), dataIndex: 'plantype' },
        { title: this.$t('label.voice.rating.domains'), dataIndex: 'domains' },
        { title: this.$t('label.voice.rating.state'), dataIndex: 'state' },
        { title: this.$t('label.voice.rating.trunks'), dataIndex: 'trunks', align: 'right' },
        { title: this.$t('label.voice.rating.used'), dataIndex: 'used' }
      ],
      filters: [
        { key: 'type', label: 'Type', options: TRUNK_TYPES, test: (r, v) => r.trunktype === v },
        { key: 'state', label: 'State', options: ['active', 'inactive'], test: (r, v) => r.state === v }
      ]
    }
  },
  computed: {
    actions () {
      return [
        {
          key: 'state',
          scope: 'detail',
          api: 'updateVoiceOffering',
          icon: 'poweroff-outlined',
          label: this.$t('label.voice.rating.state'),
          modal: r => ({ title: (r.state === 'active' ? this.$t('label.voice.rating.deactivate') : this.$t('label.voice.rating.activate')) + ': ' + r.name, text: r.state === 'active' ? 'Inactive offerings cannot be picked for new trunks or offering changes. Trunks already on it keep it.' : 'It can be picked for new trunks again.', okText: 'OK' })
        },
        {
          key: 'delete',
          scope: 'detail',
          api: 'deleteVoiceOffering',
          danger: true,
          icon: 'delete-outlined',
          label: this.$t('label.voice.rating.delete'),
          show: r => !r.used,
          modal: r => ({ title: 'Delete draft offering ' + r.name, danger: true, okText: 'Delete offering', warning: 'No trunk has used it, so nothing is billed from it. This cannot be undone.', typed: r.name })
        }
      ]
    },
    steps () {
      const s = [{ key: 'basics', title: this.$t('label.voice.rating.step.basics') }]
      if (!this.limited) {
        s.push({ key: 'rates', title: this.$t('label.voice.rating.step.rates') }, { key: 'dids', title: this.$t('label.voice.rating.step.dids') })
      }
      s.push({ key: 'review', title: this.$t('label.voice.rating.step.review') })
      return s
    },
    step () { return this.steps[this.ws].key },
    // an offering that a trunk has used keeps only name, text, domains and state editable
    limited () { return !!(this.editing && this.editing.used && !this.copying) },
    copying () { return !!this.form.source },
    wizardTitle () {
      if (this.copying) return this.$t('label.voice.rating.copy') + ': ' + this.form.source_name
      return this.editing ? this.$t('label.voice.rating.edit') + ': ' + this.editing.name : this.$t('label.voice.rating.create')
    },
    stepOk () {
      if (this.step === 'basics') return !!this.form.name.trim()
      if (this.step === 'rates' && this.form.plantype === 'allowance') return !!this.form.allowanceminutes
      return true
    },
    formRateRows () { return this.rateRows({ rates: CATEGORIES.map(c => this.toRateRow(c.key, this.form.rates[c.key])) }) }
  },
  mounted () {
    this.load()
    callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
      this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
    }).catch(() => {})
  },
  methods: {
    fmt: dateTime,
    can: hasApi,
    load () {
      this.loading = true
      callAPI('listVoiceOfferings').then(json => {
        this.rows = listOf(json, 'listVoiceOfferings', 'voiceoffering')
        this.rows.forEach(o => {
          callAPI('listVoiceTrunkOfferings', { offeringid: o.id }).then(j => { this.trunkHistory = { ...this.trunkHistory, [o.id]: listOf(j, 'listVoiceTrunkOfferings', 'trunkoffering') } }).catch(() => {})
        })
      }).catch(this.fail).finally(() => { this.loading = false })
    },
    fail (e) { this.$message.error((e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)) },
    typeLabel (t) { return (TRUNK_TYPES.find(x => x.value === t) || {}).label || t },
    planText (o) {
      if (o.plantype === 'unlimited') return 'Unlimited'
      if (o.plantype === 'allowance') return 'Allowance: ' + o.allowanceminutes + ' min / period'
      return 'Pay as you go'
    },
    money (v) { return v === undefined || v === null || v === '' ? '' : '$' + Number(v).toFixed(6) },
    domainName (id) { const d = this.domains.find(x => x.value === id); return d ? d.label : id },
    toRateRow (cat, r) {
      return { category: cat, mode: r.mode, flagfallex: r.flagfall, inboundperminex: r.inbound, outboundperminex: r.outbound, markupmultiplier: r.markup }
    },
    rateRows (o) {
      const fmt = v => (v === undefined || v === null ? '—' : '$' + Number(v).toFixed(4))
      return (o.rates || []).map(r => {
        const m = r.mode === 'markup'
        const c = CATEGORIES.find(x => x.key === r.category)
        return { category: r.category, label: c ? c.label : r.category, mode: m ? 'Markup' : 'Rates', flagfall: m ? '—' : fmt(r.flagfallex), inbound: m ? '—' : fmt(r.inboundperminex), outbound: m ? '—' : fmt(r.outboundperminex), markup: m ? '× ' + Number(r.markupmultiplier).toFixed(2) : '—' }
      })
    },
    didRows (o) {
      return DID_TYPES.map(d => {
        const p = (o.didprices || []).find(x => x.didtype === d.key)
        return { didtype: d.key, label: d.label, price: p ? '$' + Number(p.monthlyex).toFixed(2) : 'not offered' }
      })
    },
    openWizard (o, copy) {
      const f = blankForm()
      if (o) {
        f.name = copy ? o.name + ' (copy)' : o.name
        f.displaytext = o.displaytext || ''
        f.trunktype = o.trunktype
        f.domains = (o.domains || []).map(d => d.id)
        f.plantype = o.plantype
        f.plancategories = (o.plancategories || '').split(',').filter(x => x)
        f.allowanceminutes = o.allowanceminutes || null
        ;(o.rates || []).forEach(r => {
          f.rates[r.category] = { mode: r.mode, flagfall: Number(r.flagfallex || 0), inbound: Number(r.inboundperminex || 0), outbound: Number(r.outboundperminex || 0), markup: r.markupmultiplier === undefined || r.markupmultiplier === null ? null : Number(r.markupmultiplier) }
        })
        ;(o.didprices || []).forEach(p => { f.didprices[p.didtype] = Number(p.monthlyex) })
        if (copy) {
          f.source = o.id
          f.source_name = o.name
        }
      }
      this.editing = o && !copy ? o : null
      this.form = f
      this.ws = 0
      this.wizard = true
    },
    openTester (o) {
      this.testOffering = o ? o.id : (this.rows[0] || {}).id
      this.testRows = []
      this.tester = true
    },
    runTest () {
      this.testing = true
      postAPI('testVoiceRating', { cdrlines: this.testLines, offeringid: this.testOffering })
        .then(json => { this.testRows = listOf(json, 'testVoiceRating', 'ratingtest') })
        .catch(this.fail)
        .finally(() => { this.testing = false })
    },
    payload () {
      const f = this.form
      const p = { name: f.name.trim(), displaytext: f.displaytext }
      if (!this.limited) {
        p.trunktype = f.trunktype
        p.plantype = f.plantype
        p.plancategories = f.plantype === 'payg' ? 'national,mobile' : f.plancategories.join(',')
        if (f.plantype === 'allowance') p.allowanceminutes = f.allowanceminutes
        p.rates = JSON.stringify(CATEGORIES.map(c => {
          const r = f.rates[c.key]
          return { category: c.key, mode: r.mode, flagfall: r.flagfall, inbound: r.inbound, outbound: r.outbound, markup: r.mode === 'markup' ? r.markup : null }
        }))
        const prices = {}
        Object.keys(f.didprices).forEach(k => { if (f.didprices[k] !== null && f.didprices[k] !== undefined && f.didprices[k] !== '') prices[k] = f.didprices[k] })
        p.didprices = JSON.stringify(prices)
      }
      if (f.domains.length) p.domainids = f.domains.join(',')
      return p
    },
    save () {
      this.saving = true
      const p = this.payload()
      let call
      if (this.editing) {
        p.id = this.editing.id
        if (!this.form.domains.length) p.cleardomains = true
        call = postAPI('updateVoiceOffering', p)
      } else {
        if (this.form.source) p.sourceofferingid = this.form.source
        call = postAPI('createVoiceOffering', p)
      }
      call.then(json => {
        const r = Object.values(json)[0] || {}
        this.$message.success('Offering saved')
        this.wizard = false
        this.load()
        if (r.id) this.$router.push('/voiceofferings/' + r.id)
      }).catch(this.fail).finally(() => { this.saving = false })
    },
    async handler (key, r, values) {
      if (key === 'state') {
        await postAPI('updateVoiceOffering', { id: r.id, state: r.state === 'active' ? 'inactive' : 'active' })
        return { message: 'Offering ' + (r.state === 'active' ? 'made inactive' : 'made active') }
      }
      if (key === 'delete') {
        await postAPI('deleteVoiceOffering', { id: r.id })
        return { message: 'Offering deleted', back: true }
      }
      return {}
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); font-size: 12px; margin-left: 4px; }
.lbl { color: rgba(0, 0, 0, 0.55); margin: 0 6px 0 12px; }
.vals { display: flex; align-items: center; flex-wrap: wrap; gap: 4px 0; }
.grp { white-space: nowrap; display: inline-flex; align-items: center; }
.vals .lbl:first-child { margin-left: 0; }
</style>
