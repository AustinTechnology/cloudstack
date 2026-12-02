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
  <div class="spla-hosts">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.hosts') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-input v-model:value="f.keyword" allow-clear :placeholder="$t('label.spla.windows.host.name')" style="width: 200px" @press-enter="load" />
        <a-checkbox v-model:checked="f.unprofiled" @change="load">{{ $t('label.spla.windows.unprofiled.only') }}</a-checkbox>
        <a-button @click="load"><reload-outlined /></a-button>
        <span class="spacer" />
        <span class="muted" v-if="day">{{ $t('label.spla.windows.position.day') }}: {{ day }}</span>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-table
size="small"
row-key="id"
:loading="loading"
:columns="columns"
:data-source="rows"
:pagination="{ pageSize: 25, showSizeChanger: false }"
:scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'name'">
            {{ record.name }}
            <a-tooltip :title="record.id"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'profile'">
            <span v-if="record.cores">{{ record.sockets }} × {{ record.corespersocket }} = {{ record.cores }}</span>
            <a-tag v-else color="red">{{ $t('label.spla.windows.cores.unknown') }}</a-tag>
            <a-tooltip v-if="!record.cores && record.suggestedsockets" :title="record.suggestedsource">
              <a-tag color="blue">{{ $t('label.spla.windows.suggested') }}: {{ record.suggestedsockets }} × {{ record.suggestedcorespersocket }}</a-tag>
            </a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'edition'">
            <a-tag v-if="text">{{ text }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a @click="open(record)">{{ $t('label.spla.windows.profile.set') }}</a>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-modal
v-model:visible="formOpen"
:title="$t('label.spla.windows.profile.set') + ' – ' + form.name"
width="560px"
:confirm-loading="saving"
:ok-text="$t('label.save')"
@ok="save">
      <a-alert v-if="formError" type="error" show-icon :message="formError" style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-row :gutter="12">
          <a-col :span="12"><a-form-item :label="$t('label.spla.windows.sockets')"><a-input-number v-model:value="form.sockets" :min="1" :max="16" style="width: 100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item :label="$t('label.spla.windows.cores.per.socket')"><a-input-number v-model:value="form.corespersocket" :min="1" :max="256" style="width: 100%" /></a-form-item></a-col>
        </a-row>
        <a-form-item :label="$t('label.spla.edition')" :extra="$t('label.spla.windows.edition.text')">
          <a-select v-model:value="form.edition" :options="editionOptions" />
        </a-form-item>
        <a-form-item :label="$t('label.spla.valid.from')" :extra="$t('label.spla.valid.from.text')"><a-input v-model:value="form.validfrom" type="date" /></a-form-item>
        <a-form-item :label="$t('label.spla.note')"><a-textarea v-model:value="form.note" :rows="2" /></a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText } from './util'

// Hosts with their dated physical-core profile (sockets x cores per socket and the Windows edition), the Windows Server VMs sampled on each and the host-core
// position of the latest closed day (listSplaHosts, updateSplaHost). A host with no profile shows what the shipped seed suggests.
export default {
  name: 'SplaHosts',
  data () {
    return {
      rows: [],
      day: '',
      loading: false,
      error: '',
      f: { keyword: '', unprofiled: false },
      formOpen: false,
      saving: false,
      formError: '',
      form: { name: '', id: '', sockets: 2, corespersocket: 8, edition: 'none', validfrom: '', note: '' },
      editionOptions: ['none', 'std', 'dc'].map(value => ({ value }))
    }
  },
  computed: {
    columns () {
      return [
        { title: this.$t('label.name'), dataIndex: 'name', sorter: (a, b) => (a.name || '').localeCompare(b.name || '') },
        { title: this.$t('label.cluster'), dataIndex: 'cluster' },
        { title: this.$t('label.hypervisor'), dataIndex: 'hypervisor' },
        { title: this.$t('label.spla.windows.cores'), dataIndex: 'profile' },
        { title: this.$t('label.spla.edition'), dataIndex: 'edition' },
        { title: this.$t('label.spla.valid.from'), dataIndex: 'validfrom' },
        { title: this.$t('label.spla.windows.vms'), dataIndex: 'windowsvms' },
        { title: this.$t('label.spla.windows.position'), dataIndex: 'position' },
        { title: '', dataIndex: 'actions' }
      ]
    }
  },
  created () {
    this.load()
  },
  methods: {
    load () {
      this.loading = true
      this.error = ''
      const p = {}
      if (this.f.keyword) p.keyword = this.f.keyword
      if (this.f.unprofiled) p.unprofiled = true
      callAPI('listSplaHosts', p).then(json => {
        this.rows = listOf(json, 'listSplaHosts', 'splahost')
        this.day = this.rows.length ? this.rows[0].positionday || '' : ''
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    open (r) {
      this.form = {
        id: r.id,
        name: r.name,
        sockets: r.sockets || r.suggestedsockets || 2,
        corespersocket: r.corespersocket || r.suggestedcorespersocket || 8,
        edition: r.edition || r.suggestededition || 'none',
        validfrom: '',
        note: r.note || (r.suggestedsource ? r.suggestedsource : '')
      }
      this.formError = ''
      this.formOpen = true
    },
    save () {
      const f = this.form
      const p = { hostid: f.id, sockets: f.sockets, corespersocket: f.corespersocket, edition: f.edition }
      if (f.validfrom) p.validfrom = f.validfrom
      if (f.note) p.note = f.note
      this.saving = true
      this.formError = ''
      postAPI('updateSplaHost', p).then(json => {
        const r = (json && json.updatesplahostresponse && json.updatesplahostresponse.splahost) || {}
        this.$message.success(this.$t('label.spla.windows.override.done', { n: r.reevaluateddays || 0 }) + (r.skippeddays ? ' ' + this.$t('label.spla.windows.override.skipped', { n: r.skippeddays }) : ''))
        this.formOpen = false
        this.load()
      }).catch(e => { this.formError = errText(e) }).finally(() => { this.saving = false })
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
.muted { color: #888; }
</style>
