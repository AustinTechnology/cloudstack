<!--
Licensed to the Apache Software Foundation (ASF) under one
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
      :title="$t('label.voice.porting')"
      :rows="rows"
      :loading="loading"
      :columns="columns"
      :search-fields="['carrierportid', 'numbers', 'domain', 'status', 'description']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.carrierportid + (r.domain ? ' — ' + r.domain : '')"
      :detail-rows="detailRows"
      :tabs="[{ key: 'timeline', label: $t('label.voice.ordering.port.timeline') }]"
      history-type="port"
      @refresh="load">
      <template #list-top>
        <a-alert type="info" show-icon :message="$t('label.voice.ordering.port.readonly')" :description="$t('label.voice.ordering.port.readonly.detail')" style="margin-bottom: 12px" />
      </template>

      <template #cell="{ column, record, text }">
        <a v-if="column.dataIndex === 'carrierportid'" @click.stop="$router.push('/voiceporting/' + record.id)">{{ text }}</a>
        <a-tag v-else-if="column.dataIndex === 'status'" :color="color(text)">{{ text }}</a-tag>
        <template v-else-if="column.dataIndex === 'domain'">{{ text || '—' }}</template>
        <template v-else-if="column.dataIndex === 'porttype'">{{ typeName(text) }}</template>
        <template v-else-if="column.dataIndex === 'portdate'">{{ text ? text.substring(0, 10) : '—' }}</template>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-tag :color="color(record.status)">{{ record.status }}</a-tag>
        <span class="sub">{{ record.numbers }}</span>
      </template>

      <template #detail-value="{ label, value, record }">
        <template v-if="label === $t('label.voice.ordering.port.progress')">
          <a-steps size="small" :current="current(record)" :status="failed(record) ? 'error' : 'process'" style="max-width: 1000px">
            <a-step v-for="s in stepsOf(record)" :key="s" :title="s" />
          </a-steps>
        </template>
        <template v-else>{{ value }}</template>
      </template>

      <template #tab-timeline="{ record }">
        <a-table
size="small"
:pagination="false"
:row-key="(r, i) => i"
:columns="timelineColumns"
:data-source="timelineOf(record)">
          <template #emptyText>{{ $t('label.voice.ordering.port.timeline.empty') }}</template>
        </a-table>
      </template>
    </voice-frame>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import VoiceFrame from './components/VoiceFrame.vue'
import { dateTime } from './util'

// OTW's own statuses, in the order the portal moves a port through them (OTW-API-CONTRACT section 2). Read-only (D17): customers see their own
// domain's ports (number, status, date, timeline); an administrator also links a port to a domain and chooses the routing applied on completion.
const STEPS = ['Unsigned', 'Awaiting NetSIP', 'Awaiting Upstream', 'Awaiting Upstream - Received', 'Awaiting Upstream - Accepted', 'Awaiting Upstream - Date Assigned', 'Completed']
const ENDS = ['Awaiting Upstream - Rejected', 'Awaiting Upstream - Withdrawn', 'Customer Withdrawn', 'Expired']
const TYPES = { A: 'Cat A', C: 'Cat C', 1300: '1300', '13xxxx': '13xxxx', 1800: '1800', S: 'Special' }

export default {
  name: 'VoicePorting',
  components: { VoiceFrame },
  data () {
    return {
      rows: [],
      loading: false,
      domains: [],
      columns: [
        { title: this.$t('label.voice.ordering.port.id'), dataIndex: 'carrierportid', sorter: (a, b) => Number(a.carrierportid) - Number(b.carrierportid) },
        { title: this.$t('label.voice.ordering.customer'), dataIndex: 'domain' },
        { title: this.$t('label.voice.ordering.numbers'), dataIndex: 'numbers' },
        { title: this.$t('label.voice.ordering.port.type'), dataIndex: 'porttype' },
        { title: this.$t('label.voice.ordering.port.status'), dataIndex: 'status' },
        { title: this.$t('label.voice.ordering.port.updated'), dataIndex: 'lastupdated' },
        { title: this.$t('label.voice.ordering.port.date'), dataIndex: 'portdate' }
      ],
      timelineColumns: [
        { title: this.$t('label.voice.core.when.awst'), dataIndex: 'when', width: 180 },
        { title: this.$t('label.voice.ordering.port.status'), dataIndex: 'status', width: 280 },
        { title: this.$t('label.voice.core.detail'), dataIndex: 'note' }
      ],
      filters: [
        { key: 'state', label: this.$t('label.voice.ordering.port.list'), options: ['active', 'inactive', 'completed'], default: 'active', test: (r, v) => r.liststate === v }
      ],
      actions: [
        {
          key: 'link',
          label: this.$t('label.voice.ordering.port.link'),
          icon: 'link-outlined',
          scope: 'detail',
          api: 'linkVoicePort',
          modal: r => ({
            title: this.$t('label.voice.ordering.port.link.title'),
            text: this.$t('label.voice.ordering.port.link.text'),
            okText: this.$t('label.voice.ordering.port.link'),
            fields: [
              { name: 'domainid', label: this.$t('label.voice.ordering.customer'), type: 'select', required: true, default: () => r.domainid || '', options: () => this.domains.map(d => ({ value: d.id, label: d.path || d.name })) },
              { name: 'routetype', label: this.$t('label.voice.ordering.route.title'), type: 'select', default: 'none', options: () => [{ value: 'none', label: this.$t('label.voice.ordering.route.none') }, { value: 'trunk', label: this.$t('label.voice.ordering.route.trunk') }, { value: 'dialplan', label: this.$t('label.voice.ordering.route.dialplan') }, { value: 'pstn', label: this.$t('label.voice.ordering.route.pstn') }, { value: 'voicemail', label: this.$t('label.voice.ordering.route.voicemail') }] },
              { name: 'routetarget', label: this.$t('label.voice.ordering.port.route.target'), show: v => !['none', 'voicemail'].includes(v.routetype), help: this.$t('label.voice.ordering.route.help') }
            ]
          })
        },
        {
          key: 'portal',
          label: this.$t('label.voice.ordering.port.start'),
          icon: 'export-outlined',
          scope: 'list',
          api: 'linkVoicePort',
          primary: false
        }
      ]
    }
  },
  computed: {
    routeId () {
      const id = this.$route.params.id
      return id ? decodeURIComponent(id) : ''
    }
  },
  watch: {
    routeId (id) { if (id) this.loadDetail(id) }
  },
  created () {
    this.load()
    callAPI('listDomains', { listall: true, details: 'min' }).then(json => { this.domains = (json.listdomainsresponse && json.listdomainsresponse.domain) || [] }).catch(() => {})
  },
  methods: {
    color (s) {
      if (s === 'Completed') return 'green'
      if (ENDS.includes(s)) return 'red'
      if (s === 'Awaiting Client') return 'orange'
      return 'blue'
    },
    typeName (t) { return TYPES[t] || t || '' },
    stepsOf (r) { return ENDS.includes(r.status) ? [...STEPS.slice(0, 3), r.status] : STEPS },
    current (r) {
      const i = this.stepsOf(r).indexOf(r.status)
      return i < 0 ? 0 : i
    },
    failed (r) { return ENDS.includes(r.status) },
    timelineOf (r) {
      try { return r.timeline ? JSON.parse(r.timeline).map(t => ({ ...t, when: t.when })) : [] } catch (e) { return [] }
    },
    detailRows (r) {
      const rows = [
        [this.$t('label.voice.ordering.port.progress'), ''],
        [this.$t('label.voice.ordering.customer'), r.domain || '—'],
        [this.$t('label.voice.ordering.numbers'), r.numbers || '—'],
        [this.$t('label.voice.ordering.port.type'), this.typeName(r.porttype)],
        [this.$t('label.voice.ordering.port.status'), r.status],
        [this.$t('label.voice.ordering.port.date'), r.portdate ? r.portdate.substring(0, 10) : '—'],
        [this.$t('label.voice.ordering.port.updated'), r.lastupdated || '—']
      ]
      // administrators also get the carrier's labels and the completion settings (the server leaves these out for everyone else)
      if (r.description !== undefined && r.description !== null) rows.push([this.$t('label.voice.ordering.port.description'), r.description])
      if (r.losingcarrier) rows.push([this.$t('label.voice.ordering.port.losing'), r.losingcarrier])
      if (r.followupdate) rows.push([this.$t('label.voice.ordering.port.followup'), r.followupdate])
      if (r.completionrouting) rows.push([this.$t('label.voice.ordering.port.completion.routing'), r.completionrouting])
      if (r.completionapplied) rows.push([this.$t('label.voice.ordering.port.completion.applied'), dateTime(r.completionapplied)])
      return rows
    },
    load () {
      this.loading = true
      callAPI('listVoicePorts', {})
        .then(json => { this.rows = (json.listvoiceportsresponse && json.listvoiceportsresponse.voiceport) || [] })
        .catch(e => { this.rows = []; this.$message.error(this.errorText(e)) })
        .finally(() => { this.loading = false })
    },
    // opening a port reads its status history from the carrier when the stored copy is older than five minutes
    loadDetail (id) {
      callAPI('listVoicePorts', { id, details: true }).then(json => {
        const d = ((json.listvoiceportsresponse && json.listvoiceportsresponse.voiceport) || [])[0]
        if (d) this.rows = this.rows.map(r => (r.id === d.id ? d : r))
      }).catch(() => {})
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    routingJson (v) {
      const t = (v.routetarget || '').trim()
      const map = { trunk: 'TRUNK', dialplan: 'DIALPLAN', pstn: 'PSTN', voicemail: 'VOICEMAIL' }
      if (!v.routetype || v.routetype === 'none' || (v.routetype !== 'voicemail' && !t)) return undefined
      return JSON.stringify([{ type: map[v.routetype], target: v.routetype === 'voicemail' ? '' : t }])
    },
    async handler (key, record, values) {
      if (key === 'portal') {
        window.open('https://portal.overthewire.com.au/voice/porting_in/new', '_blank', 'noopener')
        return { message: this.$t('label.voice.ordering.port.start.opened') }
      }
      if (key === 'link') {
        await postAPI('linkVoicePort', { id: record.id, domainid: values.domainid, routing: this.routingJson(values) })
        return { message: this.$t('label.voice.ordering.port.linked') }
      }
      return {}
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); margin-left: 8px; }
:deep(.ant-steps-item-title) { white-space: nowrap; font-size: 12px; }
</style>
