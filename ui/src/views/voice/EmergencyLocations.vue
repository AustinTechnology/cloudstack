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
      :title="$t('label.voice.emergency')"
      :rows="rows"
      :loading="loading"
      row-key="id"
      :columns="columns"
      :search-fields="['name', 'address', 'locid', 'carrierid', 'contactname', 'numbers', 'domain']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.name || r.carrierid"
      :detail-rows="detailRows"
      :tabs="tabs"
      history-type="ipnd"
      jobs-type="ipnd"
      domain-filter
      @refresh="load">
      <template #list-top>
        <a-alert
          v-if="unlocated.length"
          type="warning"
          show-icon
          style="margin-bottom: 12px"
          :message="unlocated.length + (unlocated.length === 1 ? ' number has' : ' numbers have') + ' no emergency location'"
          :description="'Emergency (000) calls from these numbers carry no registered address: ' + unlocated.map(n => n.number).join(', ')">
          <template #action><a-button size="small" @click="$router.push({ path: '/voicenumbers' })">Open Numbers</a-button></template>
        </a-alert>
        <a-alert
          v-if="matchJob"
          type="info"
          show-icon
          style="margin-bottom: 12px"
          message="LocID match running in the background (about 12 s per location). Refresh to see the results." />
        <div v-if="autoRows.length && canSetLocId" class="bar">
          <a-button type="primary" ghost :loading="confirming" @click="confirmAuto"><check-outlined /> Confirm {{ autoRows.length }} exact LocID match(es)</a-button>
        </div>
      </template>

      <template #cell="{ column, record, text }">
        <template v-if="column.dataIndex === 'name'"><a @click.stop="open(record)">{{ text || record.carrierid }}</a></template>
        <template v-else-if="column.dataIndex === 'locid'">
          <span v-if="text" class="mono">{{ text }}</span>
          <a-tag v-else-if="record.matchstate === 'auto'" color="green">exact match found</a-tag>
          <a-tag v-else-if="record.matchstate === 'pick'" color="blue">pick a match</a-tag>
          <span v-else class="sub">unmatched</span>
        </template>
        <template v-else-if="column.dataIndex === 'numbercount'">
          <a-tooltip v-if="record.numbers" :title="record.numbers.split(',').join(', ')"><span>{{ text }}</span></a-tooltip>
          <template v-else>0</template>
        </template>
        <template v-else-if="column.dataIndex === 'flags'">
          <a-tooltip v-for="f in flagsOf(record)" :key="f.key" :title="f.title"><a-tag :color="f.color">{{ f.label }}</a-tag></a-tooltip>
        </template>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <span class="sub">OTW location {{ record.carrierid }}</span>
        <a-tooltip v-for="f in flagsOf(record)" :key="f.key" :title="f.title"><a-tag :color="f.color" style="margin-left: 6px">{{ f.label }}</a-tag></a-tooltip>
      </template>

      <template #tab-numbers="{ record }">
        <a-alert type="info" show-icon style="margin-bottom: 12px" message="Emergency (000) calls from these numbers are delivered with this location's address." />
        <a-table size="small" :pagination="false" row-key="number" :columns="numberColumns" :data-source="numbersAt(record)">
          <template #emptyText>No number uses this location.</template>
        </a-table>
        <div v-if="canAssign(record)" style="margin-top: 12px; display: flex; gap: 8px">
          <a-select
            v-model:value="moveNumbers"
            mode="multiple"
            :options="pickerOf(record)"
            option-filter-prop="label"
            placeholder="Numbers of this tenant to move here"
            style="min-width: 420px" />
          <a-button type="primary" :disabled="!moveNumbers.length" :loading="moving" @click="move(record)">Move here</a-button>
        </div>
      </template>

      <template #tab-match="{ record }">
        <p class="sub">Carbon candidates from the last LocID match{{ record.matchstate ? ' (' + record.matchstate + ')' : '' }}. Using one sets the LocID in CloudStack only; nothing is sent to OTW.</p>
        <a-table size="small" :pagination="false" :row-key="c => c.locid" :columns="matchColumns" :data-source="matchCandidates(record)">
          <template #bodyCell="{ column, record: c }">
            <a-button v-if="column.key === 'use'" size="small" :disabled="!canSetLocId" @click="useMatch(record, c)">Use</a-button>
          </template>
          <template #emptyText>No match run yet for this location (use Match LocIDs on the list).</template>
        </a-table>
      </template>
    </voice-frame>

    <ipnd-wizard
      :visible="wizardOpen"
      :replace="replacing"
      :domains="domains"
      :domains-loading="domainsLoading"
      :numbers-all="numbers"
      @close="wizardOpen = false"
      @done="created" />
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import VoiceFrame from './components/VoiceFrame.vue'
import IpndWizard from './components/IpndWizard.vue'
import { hasApi } from './access'
import { assignAction, isVoiceAdmin, tenantColumn, UNASSIGNED } from './tenant'
import { listOf, dateTime } from './util'
import { flagsOf, matchCandidates, withoutLocation } from './ipnd'

const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}

// Voice -> Emergency Locations (DESIGN 21.5): every OTW emergency (IPND) location with its tenant, nbn LocID, address, contact, the numbers using
// it and its flags. New / Replace run the OTW create wizard (OTW has no edit: replace = create, move the numbers, delete the old one).
export default {
  name: 'VoiceEmergencyLocations',
  components: { VoiceFrame, IpndWizard },
  data () {
    return {
      rows: [],
      numbers: [],
      loading: false,
      domains: [],
      domainsLoading: false,
      wizardOpen: false,
      replacing: null,
      moveNumbers: [],
      moving: false,
      confirming: false,
      matchJob: '',
      tabs: [{ key: 'numbers', label: 'Numbers' }, { key: 'match', label: 'LocID match' }],
      filters: [
        { key: 'locid', label: 'LocID', options: [{ value: 'unmatched', label: 'Unmatched' }, { value: 'matched', label: 'Matched' }], test: (r, v) => (v === 'unmatched') === !r.locid },
        { key: 'flag', label: 'Flag', options: [{ value: 'missing', label: 'Missing fields' }, { value: 'unused', label: 'Unused' }, { value: 'stale', label: 'Stale' }, { value: 'duplicate', label: 'Duplicate' }, { value: 'shared', label: 'Shared' }, { value: 'upload', label: 'Upload errors' }], test: (r, v) => flagsOf(r).some(f => f.key === v) }
      ],
      numberColumns: [
        { title: 'Number', dataIndex: 'number' },
        { title: 'Alias', dataIndex: 'alias' },
        { title: 'Kind', dataIndex: 'kind' }
      ],
      matchColumns: [
        { title: 'LocID', dataIndex: 'locid' },
        { title: 'Carbon address', dataIndex: 'formatted' },
        { title: '', key: 'use', width: 80 }
      ],
      actions: [
        { key: 'new', label: 'New location', icon: 'plus-outlined', primary: true, scope: 'list', api: 'createVoiceEmergencyLocation', open: () => this.openWizard(null) },
        { key: 'match', label: 'Match LocIDs', icon: 'aim-outlined', scope: 'list', api: 'matchVoiceEmergencyLocations' },
        { key: 'replace', label: 'Replace address', icon: 'swap-outlined', scope: 'detail', api: 'replaceVoiceEmergencyLocation', perm: r => !!(r && r.canedit), open: r => this.openWizard(r) },
        {
          key: 'locid',
          label: 'Set LocID',
          icon: 'environment-outlined',
          scope: 'detail',
          api: 'setVoiceEmergencyLocationLocId',
          modal: r => ({
            title: 'LocID of ' + (r.name || r.carrierid),
            text: 'The nbn LocID is kept in CloudStack only (IPND has no LocID field); nothing is sent to OTW. Leave it empty to clear it.',
            okText: 'Save',
            fields: [
              { name: 'locid', label: 'LocID', default: r.locid || '', placeholder: 'LOC000123456789', notice: v => (v.locid && !/^LOC\d{12}$/.test(v.locid.trim().toUpperCase()) ? { type: 'error', message: 'LOC followed by 12 digits' } : null) },
              { name: 'source', label: 'Source', type: 'select', default: 'manual', options: ['manual', 'carbon', 'import'] }
            ]
          })
        },
        {
          key: 'delete',
          label: 'Delete',
          icon: 'delete-outlined',
          danger: true,
          scope: 'detail',
          api: 'deleteVoiceEmergencyLocation',
          modal: r => ({
            title: 'Delete emergency location ' + (r.name || r.carrierid),
            danger: true,
            okText: 'Delete',
            warning: Number(r.numbercount) > 0 ? r.numbercount + ' number(s) still use it: move them first (the delete is refused).' : 'The location is deleted at OTW. This cannot be undone.',
            typed: r.carrierid
          })
        },
        assignAction({ subjectType: 'ipnd_location', noun: 'emergency location', keyOf: r => r.carrierid, nameOf: r => r.name || r.carrierid })
      ]
    }
  },
  computed: {
    columns () {
      const cols = [
        tenantColumn('domain'),
        { title: 'Name', dataIndex: 'name', sorter: (a, b) => String(a.name).localeCompare(String(b.name)) },
        { title: 'LocID', dataIndex: 'locid' },
        { title: 'Address', dataIndex: 'address' },
        { title: 'Contact', dataIndex: 'contactname' },
        { title: 'Numbers', dataIndex: 'numbercount', sorter: (a, b) => Number(a.numbercount) - Number(b.numbercount) },
        { title: 'Flags', dataIndex: 'flags' }
      ]
      return isVoiceAdmin() || this.rows.some(r => r.domainid !== (this.rows[0] || {}).domainid) ? cols : cols.slice(1)
    },
    unlocated () { return withoutLocation(this.numbers) },
    autoRows () { return this.rows.filter(r => !r.locid && r.matchstate === 'auto' && matchCandidates(r).length) },
    canSetLocId () { return hasApi('setVoiceEmergencyLocationLocId') }
  },
  created () {
    this.load()
  },
  methods: {
    flagsOf,
    matchCandidates,
    open (r) { this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(r.id) }) },
    errorText (e) { return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e) },
    load () {
      this.loading = true
      const nums = hasApi('listVoiceNumbers') ? callAPI('listVoiceNumbers', {}).then(j => listOf(j, 'listVoiceNumbers', 'voicenumber')).catch(() => []) : Promise.resolve([])
      return Promise.all([callAPI('listVoiceEmergencyLocations', {}).then(j => listOf(j, 'listVoiceEmergencyLocations', 'voiceemergencylocation')), nums])
        .then(([locs, n]) => { this.rows = locs; this.numbers = n })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => { this.loading = false })
    },
    loadDomains () {
      if (this.domains.length || this.domainsLoading) return
      this.domainsLoading = true
      callAPI('listDomains', { listall: true, details: 'min' })
        .then(json => { this.domains = ((json.listdomainsresponse || {}).domain || []).map(d => ({ value: d.id, label: d.path || d.name })).sort((a, b) => a.label.localeCompare(b.label)) })
        .catch(() => { this.domains = [] })
        .finally(() => { this.domainsLoading = false })
    },
    openWizard (r) {
      this.loadDomains()
      this.replacing = r
      this.wizardOpen = true
    },
    created (obj) {
      this.wizardOpen = false
      this.$message.success(this.replacing ? 'Location replaced: OTW location ' + obj.carrierid : 'Emergency location ' + obj.carrierid + ' created')
      this.load().then(() => { if (obj.id) this.$router.push({ path: '/' + this.$route.meta.name + '/' + encodeURIComponent(obj.id) }) })
    },
    numbersAt (r) {
      const at = String(r.numbers || '').split(',').filter(Boolean)
      return at.map(n => this.numbers.find(x => x.number === n) || { number: n })
    },
    canAssign (r) { return !!r.canedit && hasApi('assignVoiceEmergencyLocationNumbers') },
    pickerOf (r) {
      return this.numbers.filter(n => n.domainid === r.domainid && n.ipndlocationid !== r.id && !['13', '1300', '1800'].includes(n.kind))
        .map(n => ({ value: n.number, label: n.number + (n.alias ? ' — ' + n.alias : '') + (n.ipndname ? ' (now: ' + n.ipndname + ')' : ' (no location)') }))
    },
    async move (r) {
      this.moving = true
      try {
        const cmd = 'assignVoiceEmergencyLocationNumbers'
        const json = await postAPI(cmd, { id: r.id, numbers: this.moveNumbers.join(',') })
        const obj = rootOf(json, cmd).voiceemergencylocation || {}
        this.$message.success(obj.dryrun ? 'Dry run: ' + obj.message : this.moveNumbers.length + ' number(s) moved to ' + (r.name || r.carrierid))
        this.moveNumbers = []
        this.load()
      } catch (e) {
        this.$message.error(this.errorText(e))
      } finally {
        this.moving = false
      }
    },
    async useMatch (r, c) {
      try {
        await postAPI('setVoiceEmergencyLocationLocId', { id: r.id, locid: c.locid, source: 'carbon' })
        this.$message.success('LocID ' + c.locid + ' set')
        this.load()
      } catch (e) {
        this.$message.error(this.errorText(e))
      }
    },
    async confirmAuto () {
      this.confirming = true
      let n = 0
      try {
        for (const r of this.autoRows) {
          await postAPI('setVoiceEmergencyLocationLocId', { id: r.id, locid: matchCandidates(r)[0].locid, source: 'carbon' })
          n++
        }
        this.$message.success(n + ' LocID(s) set')
      } catch (e) {
        this.$message.error(this.errorText(e) + ' (' + n + ' set before the error)')
      } finally {
        this.confirming = false
        this.load()
      }
    },
    async handler (key, r, v) {
      if (key === 'match') {
        const json = await postAPI('matchVoiceEmergencyLocations', {})
        const res = rootOf(json, 'matchVoiceEmergencyLocations')
        this.matchJob = res.displaytext || 'running'
        return { message: res.displaytext || 'LocID match started' }
      }
      if (key === 'locid') {
        await postAPI('setVoiceEmergencyLocationLocId', { id: r.id, locid: (v.locid || '').trim().toUpperCase(), source: v.source })
        return { message: v.locid ? 'LocID saved' : 'LocID cleared' }
      }
      if (key === 'delete') {
        const json = await postAPI('deleteVoiceEmergencyLocation', { id: r.id })
        const res = rootOf(json, 'deleteVoiceEmergencyLocation')
        return { message: res.displaytext || 'Deleted', back: !/dry run/i.test(res.displaytext || '') }
      }
      throw new Error('Unknown action ' + key)
    },
    detailRows (r) {
      let parts = {}
      try { parts = JSON.parse(r.addressparts || '{}') } catch (e) { parts = {} }
      const rows = [
        ['OTW location', r.carrierid],
        ['Name', r.name || '—'],
        ['Address', r.address || '—'],
        ['IPND address fields', Object.keys(parts).length ? Object.entries(parts).map(([k, v]) => k + '=' + v).join(', ') : '— (read by the next sync)'],
        ['LocID', r.locid ? r.locid + ' (' + (r.locsource || '?') + (r.locmatched ? ', ' + dateTime(r.locmatched) : '') + ')' : 'unmatched'],
        ['Contact', [r.contactname, r.contactnumber].filter(Boolean).join(' — ') || '—'],
        ['Listing', { UL: 'Unlisted', LE: 'Listed', SA: 'Suppressed' }[r.listcode] || r.listcode || '—'],
        ['Updated at the carrier', r.carrierupdated ? dateTime(r.carrierupdated) : '—'],
        ['Upload errors', r.uploaderrors || 'none'],
        ['Numbers', Number(r.numbercount) ? r.numbers.split(',').join(', ') : 'none']
      ]
      rows.push(['Tenant', r.domain || UNASSIGNED])
      return rows
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); }
.mono { font-family: monospace; }
.bar { margin-bottom: 12px; }
</style>
