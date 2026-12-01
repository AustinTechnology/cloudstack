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
      :title="$t('label.voice.dialplans')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['name', 'carrierid', 'numbers', 'domain']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.name || r.carrierid"
      :detail-rows="detailRows"
      :tabs="tabs"
      history-type="dialplan"
      jobs-type="dialplan"
      domain-filter
      @refresh="load">
      <template #cell="{ column, record, text }">
        <a v-if="column.dataIndex === 'name'" @click.stop="open(record)">{{ text || record.carrierid }}</a>
        <template v-else-if="column.dataIndex === 'first'">
          <span v-if="!destinationsOf(record).length" class="sub">none</span>
          <template v-else>
            {{ destText(destinationsOf(record)[0]) }}
            <a-tag v-if="destinationsOf(record).length > 1" style="margin-left: 6px">+{{ destinationsOf(record).length - 1 }} failover</a-tag>
          </template>
        </template>
        <template v-else-if="column.dataIndex === 'numbers'">{{ split(text).length }}</template>
        <a-badge v-else-if="column.dataIndex === 'active'" :status="record.active ? 'success' : 'default'" :text="record.active ? 'Active' : 'Inactive'" />
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-badge :status="record.active ? 'success' : 'default'" :text="record.active ? 'Active' : 'Inactive'" />
        <span v-if="showDomain" class="sub"> · {{ record.domain }}</span>
      </template>

      <template #tab-destinations="{ record }">
        <p class="sub">Destinations are tried in order. Changes apply to every number whose first destination is this dialplan.</p>
        <destination-editor
          :destinations="destinationsOf(record)"
          :read-only="!canEditDestinations(record)"
          :read-only-reason="destinationsReason(record)"
          :own-trunks="trunks"
          :dialplans="dialplans.filter(d => d.id !== record.id)"
          :call-flows="callFlows"
          :allowed-countries="policy.countries"
          :allowed-classes="policy.classes"
          :freeform="policy.freeform"
          :saving="saving"
          allow-empty
          save-label="Save destinations"
          save-note="Changes can take up to 5 minutes to go live."
          @save="list => saveDestinations(record, list)" />
      </template>

      <template #tab-numbers="{ record }">
        <div style="margin-bottom: 12px">
          <a-button v-if="canAssign(record)" @click="openAssign(record)"><plus-outlined /> Assign numbers</a-button>
        </div>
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
          <template #emptyText>No numbers route to this dialplan.</template>
        </a-table>
      </template>

      <template #tab-callflows>
        <p class="sub">Call flows of this customer. They are set up by your provider and are read-only here (no call-flow editing).</p>
        <a-table
          size="small"
          row-key="id"
          :pagination="false"
          :loading="callFlowsLoading"
          :data-source="callFlows"
          :columns="callFlowColumns(false)">
          <template #bodyCell="{ column, text }">
            <template v-if="column.dataIndex === 'assignednumbers'">{{ split(text).join(', ') || '—' }}</template>
          </template>
          <template #emptyText>No call flows.</template>
        </a-table>
      </template>
    </voice-frame>

    <a-card v-if="!routeId && canCallFlows" :bordered="false" style="margin-top: 12px">
      <h3 style="margin-top: 0">{{ $t('label.voice.numbers.callflows') }}</h3>
      <p class="sub">Call flows (time-of-day and conditional routing) are set up by your provider and are read-only here. Route a number to one with the Call Flow destination.</p>
      <a-table
        size="small"
        row-key="id"
        :loading="allCallFlowsLoading"
        :data-source="allCallFlows"
        :columns="callFlowColumns(showDomain)"
        :pagination="{ pageSize: 20, showSizeChanger: false }">
        <template #bodyCell="{ column, text }">
          <template v-if="column.dataIndex === 'assignednumbers'">{{ split(text).join(', ') || '—' }}</template>
        </template>
        <template #emptyText>No call flows.</template>
      </a-table>
    </a-card>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import store from '@/store'
import VoiceFrame from './components/VoiceFrame.vue'
import DestinationEditor from './DestinationEditor.vue'
import { hasApi } from './access'
import { assignAction, isVoiceAdmin, tenantColumn, UNASSIGNED } from './tenant'
import { listOf } from './util'
import { DEST_PREFIX, DEST_TYPES } from './constants'

const split = (s) => String(s || '').split(',').map(x => x.trim()).filter(Boolean)
const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}
const done = (json, cmd, key, text) => {
  const root = rootOf(json, cmd)
  const obj = (key && root[key]) || root
  const dry = obj.dryrun || root.dryrun
  return { obj, message: dry ? 'Dry run: ' + (obj.message || root.message || 'nothing was sent to the carrier') : text }
}
const callFlowColumns = (withDomain) => {
  const cols = [
    { title: 'Name', dataIndex: 'name' },
    { title: 'Assigned numbers', dataIndex: 'assignednumbers' },
    { title: 'Active version', dataIndex: 'activeversion' },
    { title: 'Carrier id', dataIndex: 'carrierid' }
  ]
  if (withDomain) cols.push({ title: 'Domain', dataIndex: 'domain' })
  return cols
}

export default {
  name: 'VoiceDialplans',
  components: { VoiceFrame, DestinationEditor },
  data () {
    return {
      rows: [],
      loading: false,
      saving: false,
      detailDomain: null,
      trunks: [],
      dialplans: [],
      callFlows: [],
      callFlowsLoading: false,
      allCallFlows: [],
      allCallFlowsLoading: false,
      domainNumbers: [],
      domains: [],
      filters: [
        { key: 'active', label: 'Status', options: [{ value: 'a', label: 'Active' }, { value: 'i', label: 'Inactive' }], test: (r, v) => (v === 'a') === !!r.active }
      ],
      actions: [
        {
          key: 'create',
          label: 'Create dialplan',
          primary: true,
          scope: 'list',
          api: 'createVoiceDialplan',
          modal: () => ({
            title: 'Create dialplan',
            okText: 'Create',
            fields: [
              { name: 'name', label: 'Name', required: true, placeholder: 'e.g. Business hours' },
              { name: 'domainid', label: 'Customer (domain)', type: 'select', required: true, default: this.userDomain, options: () => this.domains, show: () => this.domains.length > 1 }
            ]
          })
        },
        {
          key: 'edit',
          label: 'Edit',
          icon: 'edit-outlined',
          scope: 'detail',
          api: 'updateVoiceDialplan',
          perm: r => !!(r && r.canedit),
          modal: r => ({
            title: 'Edit dialplan ' + (r.name || r.carrierid),
            okText: 'Save',
            fields: [
              { name: 'name', label: 'Name', required: true, default: r.name || '' },
              { name: 'active', label: 'Active', type: 'switch', default: !!r.active }
            ]
          })
        },
        { key: 'destinations', label: 'Edit destinations', icon: 'swap-outlined', scope: 'detail', api: 'updateVoiceDialplan', perm: r => !!(r && r.canedit), goto: 'destinations' },
        {
          key: 'assign',
          label: 'Assign numbers',
          icon: 'number-outlined',
          scope: 'detail',
          api: 'assignVoiceDialplanNumbers',
          perm: r => !!(r && r.canedit),
          modal: r => ({
            title: 'Assign numbers to ' + (r.name || r.carrierid),
            width: 640,
            okText: 'Assign numbers',
            warning: 'This replaces the other destinations of these numbers: their whole routing becomes this dialplan. Their current routing is recorded in History.',
            fields: [{
              name: 'numbers',
              label: 'Numbers',
              type: 'multiselect',
              required: true,
              options: () => this.domainNumbers
                .filter(n => !split(r.numbers).includes(n.number))
                .map(n => ({ value: n.number, label: n.number + (n.alias ? ' — ' + n.alias : '') + (n.firstdestination ? '  (now: ' + (n.destinationname ? 'Dialplan: ' + n.destinationname : n.firstdestination) + ')' : ''), disabled: !n.canroute }))
            }]
          })
        },
        {
          key: 'delete',
          label: 'Delete',
          icon: 'delete-outlined',
          danger: true,
          scope: 'detail',
          api: 'deleteVoiceDialplan',
          perm: r => !!(r && r.canedit),
          modal: r => ({
            title: 'Delete dialplan ' + (r.name || r.carrierid),
            danger: true,
            okText: 'Delete dialplan',
            warning: (split(r.numbers).length ? split(r.numbers).length + ' number(s) route to this dialplan first; route them elsewhere before deleting it, or their calls fail. ' : '') + 'This cannot be undone.'
          })
        },
        assignAction({ subjectType: 'dialplan', noun: 'dialplan', keyOf: r => r.carrierid })
      ]
    }
  },
  computed: {
    userDomain () { return (store.getters.userInfo || {}).domainid },
    // admins always see the owner (blank = Unassigned); a tenant sees it only when its rows span several domains
    showDomain () { return isVoiceAdmin() || this.rows.some(r => r.domainid && r.domainid !== this.userDomain) },
    columns () {
      const cols = [
        { title: 'Name', dataIndex: 'name', sorter: (a, b) => String(a.name || '').localeCompare(String(b.name || '')) },
        { title: 'First destination', dataIndex: 'first' },
        { title: 'Numbers', dataIndex: 'numbers' },
        { title: 'Status', dataIndex: 'active' }
      ]
      if (this.showDomain) cols.push(tenantColumn('domain'))
      return cols
    },
    routeId () { return this.$route.params.id ? decodeURIComponent(this.$route.params.id) : '' },
    current () { return this.rows.find(r => r.id === this.routeId) || null },
    canCallFlows () { return hasApi('listVoiceCallFlows') },
    tabs () {
      const t = [
        { key: 'destinations', label: this.$t('label.voice.numbers.tab.destinations') },
        { key: 'numbers', label: this.$t('label.voice.numbers.tab.assigned') }
      ]
      if (this.canCallFlows) t.push({ key: 'callflows', label: this.$t('label.voice.numbers.callflows') })
      return t
    },
    numberIndex () { return Object.fromEntries(this.domainNumbers.map(n => [n.number, n])) },
    // dialplans carry no routing policy of their own: the domain's PSTN whitelist, self-service classes and free-form flag come from its numbers
    policy () {
      const n = this.domainNumbers[0]
      return {
        countries: n && n.allowedcountries ? split(n.allowedcountries) : ['AU'],
        classes: n ? split(n.allowedclasses) : [],
        freeform: !!(n && n.freeform)
      }
    }
  },
  watch: {
    current (r) { if (r) this.loadDomainData(r.domainid) }
  },
  created () {
    this.load()
    this.loadDomains()
    this.loadAllCallFlows()
  },
  methods: {
    split,
    callFlowColumns,
    open (r) { this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r.id) }) },
    canEdit (r) { return !!r.canedit && hasApi('updateVoiceDialplan') },
    // a dialplan that uses destination types only the portal can write (RINGALL, ANSWER, PLAYBACK) is shown read-only so a save cannot drop them
    canEditDestinations (r) { return this.canEdit(r) && r.destinationseditable !== false },
    destinationsReason (r) {
      if (!this.canEdit(r)) return 'Editing this dialplan is not available to your account.'
      return r.destinationseditable === false ? 'This dialplan uses destination types that can only be edited in the OTW portal. Its name, active state and numbers can still be changed here.' : ''
    },
    canAssign (r) { return !!r.canedit && hasApi('assignVoiceDialplanNumbers') },
    destinationsOf (r) {
      if (Array.isArray(r.destinations)) return r.destinations
      try {
        const list = JSON.parse(r.destinations || '[]')
        return Array.isArray(list) ? list : []
      } catch (e) {
        return []
      }
    },
    destText (d) {
      const t = DEST_TYPES.find(x => x.kind === d.type)
      if (d.type === 'SIP_URI') return 'SIP/' + d.target
      if (d.type === 'TRUNK') return 'SIP/' + d.target + '@sip.netsip.net.au'
      if (d.type === 'DIALPLAN') { const p = this.rows.find(x => String(x.carrierid) === String(d.target)); return 'Dialplan ' + (p ? p.name : d.target) }
      return (t ? DEST_PREFIX[t.value] : d.type + '/') + (d.target || '')
    },
    load () {
      this.loading = true
      return callAPI('listVoiceDialplans', {})
        .then(json => { this.rows = listOf(json, 'listVoiceDialplans', 'voicedialplan') })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => {
          this.loading = false
          if (this.current) this.loadDomainData(this.current.domainid, true)
        })
    },
    loadDomains () {
      callAPI('listDomains', { listall: true, details: 'min' })
        .then(json => {
          this.domains = ((json.listdomainsresponse || {}).domain || []).map(d => ({ value: d.id, label: d.path || d.name })).sort((a, b) => a.label.localeCompare(b.label))
        })
        .catch(() => { this.domains = [] })
    },
    loadAllCallFlows () {
      if (!this.canCallFlows) return
      this.allCallFlowsLoading = true
      callAPI('listVoiceCallFlows', {})
        .then(json => { this.allCallFlows = listOf(json, 'listVoiceCallFlows', 'voicecallflow') })
        .catch(() => { this.allCallFlows = [] })
        .finally(() => { this.allCallFlowsLoading = false })
    },
    loadDomainData (domainid, force) {
      if (!force && this.detailDomain === domainid) return
      this.detailDomain = domainid
      const p = domainid ? { domainid } : {}
      const get = (cmd, key, params) => hasApi(cmd) ? callAPI(cmd, params).then(j => listOf(j, cmd, key)).catch(() => []) : Promise.resolve([])
      get('listVoiceTrunks', 'voicetrunk', { ...p, type: 'sip' }).then(l => { this.trunks = l })
      this.dialplans = this.rows.filter(d => d.domainid === domainid)
      get('listVoiceNumbers', 'voicenumber', p).then(l => { this.domainNumbers = l })
      this.callFlowsLoading = true
      get('listVoiceCallFlows', 'voicecallflow', p).then(l => { this.callFlows = l }).finally(() => { this.callFlowsLoading = false })
    },
    openAssign (r) {
      this.$refs.frame.runAction(this.actions.find(a => a.key === 'assign'), r)
    },
    saveDestinations (r, list) {
      this.$refs.frame.finish({ key: 'savedest', label: 'Destinations saved' }, r, { destinations: list })
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    async handler (key, r, v) {
      if (key === 'create') {
        const json = await postAPI('createVoiceDialplan', { name: String(v.name).trim(), domainid: v.domainid || this.userDomain })
        const res = done(json, 'createVoiceDialplan', 'voicedialplan', 'Dialplan created. Add its destinations next.')
        return { message: res.message, navigate: res.obj.id ? '/' + this.$route.meta.name + '/' + encodeURIComponent(res.obj.id) : null }
      }
      if (key === 'edit') {
        const json = await postAPI('updateVoiceDialplan', { id: r.id, name: String(v.name).trim(), active: !!v.active })
        return { message: done(json, 'updateVoiceDialplan', 'voicedialplan', 'Dialplan saved').message }
      }
      if (key === 'savedest') {
        this.saving = true
        try {
          const json = await postAPI('updateVoiceDialplan', { id: r.id, destinations: JSON.stringify(v.destinations) })
          return { message: done(json, 'updateVoiceDialplan', 'voicedialplan', 'Destinations saved. They may take up to 5 minutes to go live.').message }
        } finally {
          this.saving = false
        }
      }
      if (key === 'assign') {
        const json = await postAPI('assignVoiceDialplanNumbers', { id: r.id, numbers: v.numbers.join(','), replacedestinations: true })
        return { message: done(json, 'assignVoiceDialplanNumbers', 'voicedialplan', v.numbers.length + ' number(s) now route to ' + (r.name || r.carrierid)).message }
      }
      if (key === 'delete') {
        const json = await postAPI('deleteVoiceDialplan', { id: r.id })
        return { message: done(json, 'deleteVoiceDialplan', null, 'Dialplan deleted').message, back: true }
      }
      throw new Error('Unknown action ' + key)
    },
    detailRows (r) {
      const rows = [
        ['Name', r.name || '—'],
        ['Status', r.active ? 'Active' : 'Inactive'],
        ['Destinations', this.destinationsOf(r).map(this.destText).join('  →  ') || 'none'],
        ['Numbers routed here', split(r.numbers).length],
        ['Carrier id', r.carrierid || '—']
      ]
      if (this.showDomain) rows.push(['Tenant', r.domain || UNASSIGNED])
      return rows
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); }
</style>
