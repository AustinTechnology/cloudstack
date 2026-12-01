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
      :title="$t('label.voice.numbers')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['number', 'alias', 'firstdestination', 'ipndname', 'ipndaddress', 'domain']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.number + (r.alias ? ' — ' + r.alias : '')"
      :detail-rows="detailRows"
      :tabs="tabs"
      history-type="number"
      jobs-type="number"
      domain-filter
      :row-class="r => highlight.includes(r.number) ? 'voice-new-row' : ''"
      @domain="d => limitDomain = d"
      @refresh="refresh">
      <template #list-top>
        <limit-notice :resources="['dids']" :domainid="limitDomain || null" />
        <div v-if="canOrder" class="order-bar">
          <a-button type="primary" @click="orderOpen = true"><template #icon><shopping-outlined /></template> {{ $t('label.voice.ordering.open') }}</a-button>
        </div>
      </template>

      <template #cell="{ column, record, text }">
        <template v-if="column.dataIndex === 'number'">
          <a @click.stop="open(record)">{{ text }}</a>
          <a-tag v-if="Number(record.rangesize) > 1" style="margin-left: 6px">range of {{ record.rangesize }}</a-tag>
          <a-tag v-if="highlight.includes(record.number)" color="green" style="margin-left: 6px">new</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'alias'">
          {{ text }}
          <a-tooltip v-if="record.unrouted" title="New number that has not been routed yet: calls to it fail until you set its destinations.">
            <a-tag color="orange" style="margin-left: 6px"><warning-outlined /> unrouted</a-tag>
          </a-tooltip>
        </template>
        <a-badge v-else-if="column.dataIndex === 'status'" :status="statusBadge(text)" :text="text" />
        <template v-else-if="column.dataIndex === 'firstdestination'"><destination-text :record="record" /></template>
        <template v-else-if="column.dataIndex === 'ipndname'">
          <a-tooltip v-if="record.ipndaddress" :title="text"><span>{{ record.ipndaddress }}</span></a-tooltip>
          <template v-else-if="text">{{ text }}</template>
          <span v-else-if="['13', '1300', '1800'].includes(record.kind)" class="sub">not required (inbound only)</span>
          <template v-else>—</template>
        </template>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-badge :status="statusBadge(record.status)" :text="record.status" />
        <span v-if="showDomain" class="sub"> · {{ record.domain }}</span>
        <a-tag v-if="record.unrouted" color="orange" style="margin-left: 8px"><warning-outlined /> New number, not routed yet</a-tag>
      </template>

      <template #tab-routing="{ record }">
        <a-alert
          v-if="record.unrouted"
          type="warning"
          show-icon
          message="This new number has not been routed yet"
          description="Calls to it fail until its destinations are saved. Add at least one destination and save."
          style="margin-bottom: 12px" />
        <p v-if="record.destinationsread" class="sub">Destinations read from the carrier {{ dateTime(record.destinationsread) }}.</p>
        <destination-editor
          :destinations="destinationsOf(record)"
          :read-only="!canRoute(record)"
          :read-only-reason="canRoute(record) ? '' : 'Routing of this number is not available to your account; ask your provider to change it.'"
          :own-trunks="trunks"
          :dialplans="dialplans"
          :call-flows="callFlows"
          :allowed-countries="split(record.allowedcountries)"
          :allowed-classes="split(record.allowedclasses)"
          :freeform="!!record.freeform"
          :saving="saving"
          @save="list => saveRouting(record, list)" />
      </template>

      <template #tab-emergency="{ record }">
        <a-alert
          type="info"
          show-icon
          message="Emergency (000) calls from this number are delivered with this registered address (IPND)."
          style="margin-bottom: 12px" />
        <a-descriptions bordered size="small" :column="1" :label-style="{ width: '240px' }">
          <a-descriptions-item label="Location">{{ record.ipndname || '—' }}</a-descriptions-item>
          <a-descriptions-item label="Address">{{ record.ipndaddress || '—' }}</a-descriptions-item>
        </a-descriptions>
        <a-button v-if="canIpnd(record)" style="margin-top: 12px" @click="openIpnd(record)"><environment-outlined /> Change emergency address</a-button>
        <p v-else class="sub" style="margin-top: 12px">Changing the emergency address is not enabled for your account; ask your provider.</p>
      </template>
    </voice-frame>
    <a-modal
      v-if="canOrder"
      :visible="orderOpen"
      :title="$t('label.voice.order')"
      :width="960"
      :footer="null"
      :mask-closable="false"
      destroy-on-close
      @cancel="closeOrder">
      <order-wizard embedded @ordered="o => ordered = o" @close="closeOrder" />
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import store from '@/store'
import VoiceFrame from './components/VoiceFrame.vue'
import LimitNotice from './components/LimitNotice.vue'
import DestinationEditor from './DestinationEditor.vue'
import OrderWizard from './Order.vue'
import { hasApi } from './access'
import { assignAction, isVoiceAdmin, tenantColumn, UNASSIGNED } from './tenant'
import { listOf, dateTime } from './util'

import DestinationText, { destinationLabel } from './components/DestinationText.vue'

const split = (s) => String(s || '').split(',').map(x => x.trim()).filter(Boolean)
const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}
// write commands answer with the object; in dry-run mode it carries `dryrun: true` and a `message` (nothing was sent to the carrier)
const done = (json, cmd, key, text) => {
  const root = rootOf(json, cmd)
  const obj = (key && root[key]) || root
  const dry = obj.dryrun || root.dryrun
  return { obj, message: dry ? 'Dry run: ' + (obj.message || root.message || 'nothing was sent to the carrier') : text }
}

export default {
  name: 'VoiceNumbers',
  components: { VoiceFrame, LimitNotice, DestinationEditor, OrderWizard, DestinationText },
  data () {
    return {
      rows: [],
      limitDomain: '',
      orderOpen: false,
      ordered: null,
      highlight: [],
      loading: false,
      saving: false,
      detailDomain: null,
      locationsFor: null,
      trunks: [],
      dialplans: [],
      callFlows: [],
      locations: [],
      tabs: [
        { key: 'routing', label: this.$t('label.voice.numbers.tab.routing') },
        { key: 'emergency', label: this.$t('label.voice.numbers.tab.emergency') }
      ],
      filters: [
        { key: 'routed', label: 'Routing', options: [{ value: 'unrouted', label: 'Not routed yet' }, { value: 'routed', label: 'Routed' }], test: (r, v) => (v === 'unrouted') === !!r.unrouted },
        { key: 'kind', label: 'Kind', options: [{ value: 'geographic', label: 'Geographic' }, { value: '13', label: '13' }, { value: '1300', label: '1300' }, { value: '1800', label: '1800' }, { value: 'mobile', label: 'Mobile' }, { value: 'other', label: 'Other' }], test: (r, v) => r.kind === v }
      ],
      actions: [
        { key: 'routing', label: 'Edit routing', icon: 'swap-outlined', scope: 'detail', api: 'updateVoiceNumberRouting', perm: r => !!(r && r.canroute), goto: 'routing' },
        {
          key: 'alias',
          label: 'Edit alias',
          icon: 'edit-outlined',
          scope: 'detail',
          api: 'updateVoiceNumber',
          perm: r => !!(r && r.canroute),
          modal: r => ({
            title: 'Edit alias of ' + r.number,
            okText: 'Save',
            fields: [{ name: 'alias', label: 'Alias', default: r.unrouted ? '' : (r.alias || ''), placeholder: 'e.g. Reception' }]
          })
        },
        {
          key: 'ipnd',
          label: 'Change emergency address',
          icon: 'environment-outlined',
          scope: 'detail',
          api: 'setVoiceNumberEmergencyLocation',
          perm: r => !!(r && r.canipnd),
          modal: r => ({
            title: 'Change emergency address of ' + r.number,
            okText: 'Save',
            width: 640,
            text: 'Emergency (000) calls are delivered with the registered address of the chosen location. Only complete locations of this customer can be chosen.',
            fields: [{
              name: 'locationid',
              label: 'Emergency location',
              type: 'select',
              required: true,
              default: r.ipndlocationid || undefined,
              options: () => this.locations.map(l => ({
                value: l.id,
                label: (l.name || l.carrierid) + (l.address ? ' — ' + l.address : '') + (l.missingfields ? ' (incomplete: ' + l.missingfields + ')' : ''),
                disabled: !!l.missingfields
              }))
            }]
          })
        },
        {
          key: 'cancel',
          label: 'Cancel number',
          icon: 'delete-outlined',
          danger: true,
          scope: 'detail',
          api: 'cancelVoiceNumber',
          modal: r => ({
            title: 'Cancel number ' + r.number,
            danger: true,
            okText: 'Cancel number',
            warning: 'The number is released to the carrier and cannot be recovered. Calls to it stop working.',
            typed: r.number
          })
        },
        assignAction({ subjectType: 'did', noun: 'number', keyOf: r => r.number })
      ]
    }
  },
  computed: {
    userDomain () { return (store.getters.userInfo || {}).domainid },
    // admins always see the owner (blank = Unassigned); a tenant sees it only when its rows span several domains
    showDomain () { return isVoiceAdmin() || this.rows.some(r => r.domainid && r.domainid !== this.userDomain) },
    columns () {
      const cols = [
        { title: 'Number', dataIndex: 'number', sorter: (a, b) => String(a.number).localeCompare(String(b.number)) },
        { title: 'Alias', dataIndex: 'alias' },
        { title: 'Kind', dataIndex: 'kind' },
        { title: 'First destination', dataIndex: 'firstdestination' },
        { title: 'Emergency address', dataIndex: 'ipndname' },
        { title: 'Status', dataIndex: 'status' }
      ]
      if (this.showDomain) cols.push(tenantColumn('domain'))
      return cols
    },
    canOrder () { return hasApi('quoteVoiceNumbers') && hasApi('orderVoiceNumbers') },
    routeId () { return this.$route.params.id ? decodeURIComponent(this.$route.params.id) : '' }
  },
  watch: {
    routeId () { this.loadDetail() }
  },
  created () {
    this.load()
  },
  methods: {
    split,
    dateTime,
    statusBadge (s) { return { Active: 'success', active: 'success', Inactive: 'warning', Cancelled: 'default' }[s] || 'processing' },
    canRoute (r) { return !!r.canroute && hasApi('updateVoiceNumberRouting') },
    canIpnd (r) { return !!r.canipnd && hasApi('setVoiceNumberEmergencyLocation') },
    open (r) { this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r.id) }) },
    destinationsOf (r) {
      if (Array.isArray(r.destinations)) return r.destinations
      try {
        const list = JSON.parse(r.destinations || '[]')
        return Array.isArray(list) ? list : []
      } catch (e) {
        return []
      }
    },
    load () {
      this.loading = true
      return callAPI('listVoiceNumbers', {})
        .then(json => { this.rows = listOf(json, 'listVoiceNumbers', 'voicenumber') })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => {
          this.loading = false
          this.loadDetail()
        })
    },
    refresh () {
      this.load()
    },
    // closing the order wizard: when numbers were ordered, reload the list and mark them as new
    closeOrder () {
      this.orderOpen = false
      const o = this.ordered
      this.ordered = null
      if (!o) return
      this.highlight = split(o.numbers)
      this.load()
    },
    // the detail view reads the destinations live from the carrier when they are older than 5 minutes (details=true)
    loadDetail () {
      const id = this.routeId
      if (!id) return
      callAPI('listVoiceNumbers', { id, details: true }).then(json => {
        const r = listOf(json, 'listVoiceNumbers', 'voicenumber')[0]
        if (!r) return
        const i = this.rows.findIndex(x => x.id === r.id)
        if (i >= 0) this.rows.splice(i, 1, r)
        else this.rows.push(r)
        this.loadDomainData(r)
      }).catch(() => {})
    },
    loadDomainData (r) {
      if (this.detailDomain === r.domainid && this.locationsFor === !!r.canipnd) return
      this.detailDomain = r.domainid
      this.locationsFor = !!r.canipnd
      const p = r.domainid ? { domainid: r.domainid } : {}
      const get = (cmd, key, params) => hasApi(cmd) ? callAPI(cmd, params).then(j => listOf(j, cmd, key)).catch(() => []) : Promise.resolve([])
      get('listVoiceTrunks', 'voicetrunk', { ...p, type: 'sip' }).then(l => { this.trunks = l })
      get('listVoiceDialplans', 'voicedialplan', p).then(l => { this.dialplans = l })
      get('listVoiceCallFlows', 'voicecallflow', p).then(l => { this.callFlows = l })
      if (r.canipnd) get('listVoiceEmergencyLocations', 'voiceemergencylocation', p).then(l => { this.locations = l })
    },
    openIpnd (r) {
      const a = this.actions.find(x => x.key === 'ipnd')
      this.$refs.frame.runAction(a, r)
    },
    saveRouting (r, list) {
      this.$refs.frame.finish({ key: 'route', label: 'Routing saved' }, r, { destinations: list })
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    async handler (key, r, v) {
      if (key === 'route') {
        this.saving = true
        try {
          const json = await postAPI('updateVoiceNumberRouting', { id: r.id, destinations: JSON.stringify(v.destinations) })
          return { message: done(json, 'updateVoiceNumberRouting', 'voicenumber', 'Routing saved. It may take up to 5 minutes to go live.').message }
        } finally {
          this.saving = false
        }
      }
      if (key === 'alias') {
        const json = await postAPI('updateVoiceNumber', { id: r.id, alias: (v.alias || '').trim() })
        return { message: done(json, 'updateVoiceNumber', 'voicenumber', 'Alias saved').message }
      }
      if (key === 'ipnd') {
        const json = await postAPI('setVoiceNumberEmergencyLocation', { id: r.id, locationid: v.locationid })
        return { message: done(json, 'setVoiceNumberEmergencyLocation', 'voicenumber', 'Emergency address changed').message }
      }
      if (key === 'cancel') {
        const json = await postAPI('cancelVoiceNumber', { id: r.id, confirmation: r.number })
        return { message: done(json, 'cancelVoiceNumber', null, 'Number ' + r.number + ' cancelled').message, back: true }
      }
      throw new Error('Unknown action ' + key)
    },
    detailRows (r) {
      const rows = [
        ['Number', r.number],
        ['Alias', r.alias || '—'],
        ['Kind', r.kind || '—']
      ]
      if (Number(r.rangesize) > 1) rows.push(['Range size', r.rangesize + ' numbers'])
      rows.push(
        ['Status', r.status],
        ['First destination', destinationLabel(r)],
        ['Destinations read', r.destinationsread ? dateTime(r.destinationsread) : '—'],
        ['Emergency address', [r.ipndname, r.ipndaddress].filter(Boolean).join(' — ') || '—'],
        ['Rating trunk', r.ratingtrunk || '—']
      )
      if (this.showDomain) rows.push(['Tenant', r.domain || UNASSIGNED])
      return rows
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); }
.order-bar { margin-bottom: 12px; }
:deep(.voice-new-row td) { background: #f6ffed; }
</style>
