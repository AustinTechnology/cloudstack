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
      :title="$t('label.voice.phones')"
      :rows="rows"
      :loading="loading"
      :columns="columns"
      :search-fields="['mac', 'model', 'extension', 'extensionname', 'pbxname', 'domainname', 'firmware']"
      :filters="filters"
      :actions="actions"
      :handler="handler"
      :title-of="r => r.mac + (r.extension ? ' — ' + r.extension : '')"
      :detail-rows="detailRows"
      history-type="phone"
      jobs-type="phone"
      domain-filter
      @domain="d => limitDomain = d"
      @refresh="load">
      <template #list-top>
        <limit-notice :resources="['phones']" :domainid="limitDomain || null" />
      </template>

      <template #cell="{ column, record, text }">
        <a-tag v-if="column.dataIndex === 'regstatus'" :color="statusColor(record)">{{ statusText(record) }}</a-tag>
        <template v-else-if="column.dataIndex === 'firmware'">
          {{ text || '—' }}
          <a-tooltip v-if="record.firmwareoutdated" :title="$t('label.voice.phones.firmware.older')"><a-tag color="orange" style="margin-left: 6px">{{ $t('label.voice.phones.older') }}</a-tag></a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'extension'">{{ record.extension ? record.extension + (record.extensionname ? ' ' + record.extensionname : '') : '—' }}</template>
        <template v-else-if="column.dataIndex === 'domainname'">{{ text || '—' }}</template>
        <template v-else-if="column.dataIndex === 'lastseen'">{{ fmt(text) }}</template>
        <template v-else>{{ text }}</template>
      </template>

      <template #detail-sub="{ record }">
        <a-tag :color="statusColor(record)">{{ statusText(record) }}</a-tag>
        <span class="sub">{{ record.model }} · {{ record.pbxname || $t('label.voice.phones.no.pbx') }}</span>
      </template>

      <template #detail-value="{ label, value, record }">
        <template v-if="label === $t('label.voice.phones.firmware')">
          {{ value }}
          <a-tag v-if="record.firmwareoutdated" color="orange">{{ $t('label.voice.phones.older') }}</a-tag>
          <div class="sub">{{ $t('label.voice.phones.firmware.help') }}</div>
          <a v-if="record.pbxurl" :href="record.pbxurl" target="_blank" rel="noopener">{{ $t('label.voice.phones.open.pbx') }}</a>
        </template>
        <template v-else>{{ value }}</template>
      </template>
    </voice-frame>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import VoiceFrame from './components/VoiceFrame.vue'
import LimitNotice from './components/LimitNotice.vue'
import { dateTime, listOf } from './util'
import { hasApi } from './access'

// Deskphones (DESIGN 7.5, 18; D9): Yealink phones from every registered PSE's phone list. CloudStack calls only the PBX's phone API; the PBX registers
// the MAC in RPS itself. Everyone who may see the PBX's domain can read; add/move/reprovision/reboot/remove are admin actions; the extension change
// is offered when the server says so (`canchangeextension`: admin, or a Domain Admin with voice.selfservice.phone.extension on). Firmware upgrade is not
// an action here: the PBX has no API for it, so the page links to the PBX.
const POLL_MS = 3000
const POLL_MAX_MS = 15 * 60 * 1000

export default {
  name: 'VoicePhones',
  components: { VoiceFrame, LimitNotice },
  data () {
    return {
      limitDomain: '',
      rows: [],
      loading: false,
      pbxs: [],
      timer: null,
      columns: [
        { title: this.$t('label.voice.phones.mac'), dataIndex: 'mac', link: true, sorter: (a, b) => a.mac.localeCompare(b.mac) },
        { title: this.$t('label.voice.phones.model'), dataIndex: 'model', sorter: (a, b) => (a.model || '').localeCompare(b.model || '') },
        { title: this.$t('label.voice.phones.extension'), dataIndex: 'extension' },
        { title: this.$t('label.voice.phones.pbx'), dataIndex: 'pbxname' },
        { title: this.$t('label.voice.phones.customer'), dataIndex: 'domainname' },
        { title: this.$t('label.voice.phones.status'), dataIndex: 'regstatus' },
        { title: this.$t('label.voice.phones.firmware'), dataIndex: 'firmware' },
        { title: this.$t('label.voice.phones.last.seen'), dataIndex: 'lastseen', sorter: (a, b) => String(a.lastseen || '').localeCompare(String(b.lastseen || '')) }
      ],
      filters: [
        { key: 'pbx', label: this.$t('label.voice.phones.pbx'), options: [], test: (r, v) => r.pbxname === v },
        { key: 'status', label: this.$t('label.voice.phones.status'), options: ['Registered', 'Unregistered', 'Missing'], test: (r, v) => (v === 'Missing' ? r.state === 'Missing' : r.state !== 'Missing' && r.regstatus === v) },
        { key: 'firmware', label: this.$t('label.voice.phones.firmware'), options: [{ value: 'older', label: this.$t('label.voice.phones.firmware.older.filter') }], test: (r) => !!r.firmwareoutdated }
      ],
      actions: [
        {
          key: 'add',
          label: this.$t('label.voice.phones.add'),
          scope: 'list',
          primary: true,
          api: 'addVoicePhone',
          modal: () => ({
            title: this.$t('label.voice.phones.add'),
            text: this.$t('label.voice.phones.add.text'),
            okText: this.$t('label.voice.phones.add'),
            fields: [
              { name: 'pbxid', label: this.$t('label.voice.phones.pbx'), type: 'select', required: true, options: () => this.pbxOptions() },
              { name: 'mac', label: this.$t('label.voice.phones.mac'), required: true, placeholder: '80:5E:C0:11:22:33' },
              { name: 'model', label: this.$t('label.voice.phones.model'), required: true, placeholder: 'SIP-T46U', help: this.$t('label.voice.phones.model.help') },
              { name: 'extension', label: this.$t('label.voice.phones.extension'), required: true },
              { name: 'method', label: this.$t('label.voice.phones.method'), type: 'select', default: 'rps', options: ['rps', 'rps_fqdn'], help: this.$t('label.voice.phones.method.help') },
              { name: 'template', label: this.$t('label.voice.phones.template'), help: this.$t('label.voice.phones.template.help') }
            ]
          })
        },
        {
          key: 'extension',
          label: this.$t('label.voice.phones.change.extension'),
          icon: 'edit-outlined',
          api: 'updateVoicePhoneExtension',
          perm: r => !!(r && r.canchangeextension),
          show: r => r.state !== 'Removed' && !!r.pbxid,
          modal: r => ({
            title: this.$t('label.voice.phones.change.extension'),
            text: this.$t('label.voice.phones.change.extension.text'),
            okText: this.$t('label.voice.phones.change.extension'),
            fields: [
              { name: 'extension', label: this.$t('label.voice.phones.extension.new'), required: true, default: () => r.extension || '' },
              { name: 'reboot', label: this.$t('label.voice.phones.reboot.after'), type: 'switch', default: false }
            ]
          })
        },
        {
          key: 'move',
          label: this.$t('label.voice.phones.move'),
          icon: 'swap-outlined',
          api: 'moveVoicePhone',
          show: r => r.state !== 'Removed' && !!r.pbxid,
          modal: r => ({
            title: this.$t('label.voice.phones.move'),
            warning: this.$t('label.voice.phones.move.warning'),
            text: this.$t('label.voice.phones.move.steps'),
            width: 640,
            okText: this.$t('label.voice.phones.move'),
            fields: [
              { name: 'pbxid', label: this.$t('label.voice.phones.pbx.target'), type: 'select', required: true, options: () => this.pbxOptions().filter(o => o.value !== r.pbxid) },
              { name: 'extension', label: this.$t('label.voice.phones.extension.target'), required: true },
              { name: 'method', label: this.$t('label.voice.phones.method'), type: 'select', default: 'rps', options: ['rps', 'rps_fqdn'] },
              { name: 'reboot', label: this.$t('label.voice.phones.move.reboot'), type: 'switch', default: true, help: this.$t('label.voice.phones.move.reboot.help') }
            ]
          })
        },
        {
          key: 'reprovision',
          label: this.$t('label.voice.phones.reprovision'),
          icon: 'sync-outlined',
          api: 'reprovisionVoicePhone',
          show: r => r.state !== 'Removed' && !!r.pbxid,
          modal: () => ({ title: this.$t('label.voice.phones.reprovision'), text: this.$t('label.voice.phones.reprovision.text'), okText: this.$t('label.voice.phones.reprovision') })
        },
        {
          key: 'reboot',
          label: this.$t('label.voice.phones.reboot'),
          icon: 'poweroff-outlined',
          api: 'rebootVoicePhone',
          show: r => r.state !== 'Removed' && !!r.pbxid,
          modal: () => ({ title: this.$t('label.voice.phones.reboot'), text: this.$t('label.voice.phones.reboot.text'), okText: this.$t('label.voice.phones.reboot') })
        },
        {
          key: 'pin',
          label: this.$t('label.voice.phones.pin'),
          icon: 'key-outlined',
          api: 'getVoicePhoneRpsPin',
          show: r => r.state !== 'Removed' && !!r.pbxid
        },
        {
          key: 'openpbx',
          label: this.$t('label.voice.phones.open.pbx'),
          icon: 'export-outlined',
          perm: () => hasApi('addVoicePhone'),
          show: r => !!r.pbxurl
        },
        {
          key: 'remove',
          label: this.$t('label.voice.phones.remove'),
          icon: 'delete-outlined',
          danger: true,
          api: 'removeVoicePhone',
          show: r => r.state !== 'Removed' && !!r.pbxid,
          modal: () => ({
            title: this.$t('label.voice.phones.remove'),
            warning: this.$t('label.voice.phones.remove.warning'),
            danger: true,
            okText: this.$t('label.voice.phones.remove'),
            typed: r => r.mac
          })
        }
      ]
    }
  },
  created () {
    this.load()
    if (hasApi('listVoicePbxs')) {
      callAPI('listVoicePbxs', {}).then(json => { this.pbxs = listOf(json, 'listVoicePbxs', 'voicepbx').filter(p => p.kind === 'yeastar_pse') }).catch(() => {})
    }
    // a moved phone registers some minutes after the move: keep the open phone fresh (the Jobs tab already re-lists every 15 s)
    this.timer = setInterval(() => { if (this.$route.params.id) this.load(true) }, 15000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    fmt: dateTime,
    pbxOptions () {
      const seen = {}
      const out = []
      const add = (id, name) => { if (id && !seen[id]) { seen[id] = true; out.push({ value: id, label: name }) } }
      this.pbxs.forEach(p => add(p.id, p.name))
      this.rows.forEach(r => add(r.pbxid, r.pbxname))
      return out
    },
    statusText (r) {
      if (r.state === 'Missing') return this.$t('label.voice.phones.missing')
      if (r.state === 'Removed') return this.$t('label.voice.phones.removed')
      return r.regstatus || '—'
    },
    statusColor (r) {
      if (r.state === 'Missing') return 'orange'
      if (r.state === 'Removed') return 'default'
      return r.regstatus === 'Registered' ? 'green' : 'red'
    },
    detailRows (r) {
      return [
        [this.$t('label.voice.phones.mac'), r.mac],
        [this.$t('label.voice.phones.model'), r.model || '—'],
        [this.$t('label.voice.phones.pbx'), r.pbxname || this.$t('label.voice.phones.no.pbx')],
        [this.$t('label.voice.phones.customer'), r.domainname || '—'],
        [this.$t('label.voice.phones.extension'), r.extension ? r.extension + (r.extensionname ? ' — ' + r.extensionname : '') : '—'],
        [this.$t('label.voice.phones.status'), this.statusText(r)],
        [this.$t('label.voice.phones.method'), r.provisioningmethod || '—'],
        [this.$t('label.voice.phones.template'), r.templatename || '—'],
        [this.$t('label.voice.phones.firmware'), r.firmware || '—'],
        [this.$t('label.voice.phones.last.seen'), this.fmt(r.lastseen) || '—'],
        [this.$t('label.voice.phones.first.seen'), this.fmt(r.firstseen) || '—']
      ]
    },
    load (quiet) {
      if (!quiet) this.loading = true
      callAPI('listVoicePhones', { state: undefined })
        .then(json => {
          this.rows = listOf(json, 'listVoicePhones', 'voicephone')
          const f = this.filters.find(x => x.key === 'pbx')
          if (f) f.options = this.pbxOptions().map(o => o.label)
        })
        .catch(e => { if (!quiet) { this.rows = []; this.$message.error(this.errorText(e)) } })
        .finally(() => { this.loading = false })
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    // starts an async API and polls queryAsyncJobResult; a failed job throws the server's own message so the dialog shows it
    async runJob (command, params) {
      const json = await postAPI(command, params)
      const jobId = json[command.toLowerCase() + 'response'].jobid
      const started = Date.now()
      while (Date.now() - started < POLL_MAX_MS) {
        await new Promise(resolve => setTimeout(resolve, POLL_MS))
        const r = (await callAPI('queryAsyncJobResult', { jobid: jobId })).queryasyncjobresultresponse
        if (r.jobstatus === 1) return (r.jobresult && r.jobresult.displaytext) || ''
        if (r.jobstatus === 2) throw new Error((r.jobresult && r.jobresult.errortext) || this.$t('label.voice.phones.job.failed'))
      }
      return this.$t('label.voice.phones.job.running')
    },
    async handler (key, record, values) {
      if (key === 'openpbx') {
        window.open(record.pbxurl, '_blank', 'noopener')
        return { message: this.$t('label.voice.phones.open.pbx.hint') }
      }
      if (key === 'pin') {
        const json = await postAPI('getVoicePhoneRpsPin', { id: record.id })
        const s = json.getvoicephonerpspinresponse
        return { secret: s && s.voicesecret ? s.voicesecret.value : s && s.value, secretTitle: this.$t('label.voice.phones.pin'), secretNote: this.$t('label.voice.phones.pin.note'), message: this.$t('label.voice.phones.pin') }
      }
      let message = ''
      if (key === 'add') {
        message = await this.runJob('addVoicePhone', { pbxid: values.pbxid, mac: values.mac, model: values.model, extension: values.extension, method: values.method, template: values.template || undefined })
      } else if (key === 'extension') {
        message = await this.runJob('updateVoicePhoneExtension', { id: record.id, extension: values.extension, reboot: !!values.reboot })
      } else if (key === 'move') {
        message = await this.runJob('moveVoicePhone', { id: record.id, pbxid: values.pbxid, extension: values.extension, method: values.method, reboot: !!values.reboot })
      } else if (key === 'reprovision') {
        message = await this.runJob('reprovisionVoicePhone', { id: record.id })
      } else if (key === 'reboot') {
        message = await this.runJob('rebootVoicePhone', { id: record.id })
      } else if (key === 'remove') {
        message = await this.runJob('removeVoicePhone', { id: record.id, confirmation: record.mac })
        return { message, back: true }
      }
      return { message }
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); margin-left: 8px; }
</style>
