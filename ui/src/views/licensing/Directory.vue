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
  <div class="spla-directory">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.directory') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <a-alert v-if="!live" type="info" show-icon :message="$t('label.spla.directory.mode.off')" style="margin-bottom: 12px" />
      <a-alert type="info" :message="$t('label.spla.directory.rule')" style="margin-bottom: 12px" />
      <div class="toolbar">
        <a-select
          v-model:value="domainid"
          allow-clear
          show-search
          option-filter-prop="label"
          :placeholder="$t('label.domain')"
          style="width: 220px"
          :options="domains"
          @change="load" />
        <a-button @click="load"><reload-outlined /></a-button>
        <span class="spacer" />
        <a-button @click="openCreds"><key-outlined /> {{ $t('label.spla.directory.creds') }}</a-button>
        <a-button :disabled="!live" :loading="readingAll" @click="readAll"><sync-outlined /> {{ $t('label.spla.directory.read.all') }}</a-button>
        <a-button type="primary" @click="openForm()"><plus-outlined /> {{ $t('label.spla.directory.add') }}</a-button>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-alert
v-if="note"
type="success"
show-icon
closable
:message="note"
style="margin-bottom: 12px"
@close="note = ''" />
      <a-table
        size="small"
        row-key="id"
        :loading="loading"
        :columns="columns"
        :data-source="rows"
        :pagination="{ pageSize: 20, showSizeChanger: false }"
        :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'domain'">
            {{ record.domain }}
            <a-tooltip :title="record.domainid"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'group'">
            {{ record.groupname || record.groupid }}
            <a-tooltip :title="record.tenantid + ' / ' + record.groupid"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'productkeys'">
            <a-tag v-for="k in (record.productkeys || '').split(',')" :key="k">{{ k }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'enabled'">
            <a-tag :color="record.enabled ? 'green' : 'default'">{{ record.enabled ? $t('label.enabled') : $t('label.spla.directory.disabled') }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'lastread'">
            <span v-if="record.lastreadat">{{ dateTime(record.lastreadat) }}</span>
          </template>
          <template v-else-if="column.dataIndex === 'status'">
            <a-tooltip v-if="record.laststatus === 'failed'" :title="record.lasterror">
              <a-tag color="red">{{ record.laststatus }}</a-tag>
            </a-tooltip>
            <a-tag v-else-if="record.laststatus" color="green">{{ record.laststatus }}</a-tag>
            <a-tag v-if="record.failingdays > 0" color="orange">{{ $t('label.spla.directory.failing', { days: record.failingdays }) }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'count'">
            <strong v-if="current(record)">{{ num(record.lastcount) }}</strong>
            <span v-else-if="record.lastokcount !== undefined && record.lastokcount !== null">
              {{ num(record.lastokcount) }}
              <a-tooltip :title="record.lastokday"><a-tag color="orange">{{ $t('label.spla.directory.stale') }}</a-tag></a-tooltip>
            </span>
            <span v-else>–</span>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a-space>
              <a :class="{ disabled: !live }" @click="live && test(record)">{{ $t('label.spla.directory.test') }}</a>
              <a @click="openCounts(record)">{{ $t('label.spla.directory.counts') }}</a>
              <a @click="openForm(record)">{{ $t('label.edit') }}</a>
              <a @click="remove(record)">{{ $t('label.delete') }}</a>
            </a-space>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-modal
      v-model:visible="formOpen"
      :title="form.id ? $t('label.spla.directory.edit') : $t('label.spla.directory.add')"
      width="600px"
      :confirm-loading="saving"
      :ok-text="$t('label.save')"
      @ok="save">
      <a-alert v-if="formError" type="error" show-icon :message="formError" style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-form-item v-if="!form.id" :label="$t('label.domain')">
          <a-select v-model:value="form.domainid" show-search option-filter-prop="label" :options="domains" />
        </a-form-item>
        <a-form-item :label="$t('label.spla.directory.tenant')"><a-input v-model:value="form.tenantid" placeholder="00000000-0000-0000-0000-000000000000" /></a-form-item>
        <a-form-item :label="$t('label.spla.directory.group')"><a-input v-model:value="form.groupid" placeholder="00000000-0000-0000-0000-000000000000" /></a-form-item>
        <a-form-item :label="$t('label.spla.directory.group.name')"><a-input v-model:value="form.groupname" /></a-form-item>
        <a-form-item :label="$t('label.spla.directory.products')" :extra="$t('label.spla.directory.products.text')">
          <a-input v-model:value="form.productkeys" placeholder="rds.sal" />
        </a-form-item>
        <a-form-item><a-checkbox v-model:checked="form.enabled">{{ $t('label.enabled') }}</a-checkbox></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:visible="countsOpen" :title="$t('label.spla.directory.counts')" width="640px" :footer="null">
      <a-alert v-if="countsError" type="error" show-icon :message="countsError" style="margin-bottom: 12px" />
      <a-table
        size="small"
        row-key="day"
        :loading="countsLoading"
        :columns="countColumns"
        :data-source="counts"
        :pagination="{ pageSize: 15, showSizeChanger: false }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'status'">
            <a-tooltip v-if="record.status === 'failed'" :title="record.errorclass"><a-tag color="red">{{ record.status }}</a-tag></a-tooltip>
            <a-tag v-else color="green">{{ record.status }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'count'">{{ num(record.count) }}</template>
          <template v-else-if="column.dataIndex === 'readat'">{{ dateTime(record.readat) }}</template>
        </template>
      </a-table>
    </a-modal>

    <a-modal
      v-model:visible="credsOpen"
      :title="$t('label.spla.directory.creds')"
      width="560px"
      :confirm-loading="savingCreds"
      :ok-text="$t('label.save')"
      @ok="saveCreds">
      <a-alert v-if="credsError" type="error" show-icon :message="credsError" style="margin-bottom: 12px" />
      <a-alert type="info" :message="$t('label.spla.directory.creds.text')" style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-form-item :label="$t('label.spla.directory.creds.client')"><a-input v-model:value="creds.clientid" /></a-form-item>
        <a-form-item
          :label="$t('label.spla.directory.creds.secret')"
          :extra="secretSet ? $t('label.spla.directory.creds.secret.set') : $t('label.spla.directory.creds.secret.unset')">
          <a-input-password v-model:value="creds.clientsecret" autocomplete="new-password" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText, dateTime, num, today } from './util'

export default {
  name: 'SplaDirectory',
  data () {
    return {
      rows: [],
      loading: false,
      error: '',
      note: '',
      domains: [],
      domainid: undefined,
      live: false,
      readingAll: false,
      formOpen: false,
      saving: false,
      formError: '',
      form: this.emptyForm(),
      countsOpen: false,
      countsLoading: false,
      countsError: '',
      counts: [],
      credsOpen: false,
      savingCreds: false,
      credsError: '',
      secretSet: false,
      creds: { clientid: '', clientsecret: '' }
    }
  },
  computed: {
    columns () {
      return [
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.spla.directory.group'), dataIndex: 'group' },
        { title: this.$t('label.spla.directory.products'), dataIndex: 'productkeys' },
        { title: this.$t('label.state'), dataIndex: 'enabled' },
        { title: this.$t('label.spla.directory.last.read'), dataIndex: 'lastread' },
        { title: this.$t('label.spla.directory.status'), dataIndex: 'status' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'count' },
        { title: '', dataIndex: 'actions' }
      ]
    },
    countColumns () {
      return [
        { title: this.$t('label.spla.day'), dataIndex: 'day' },
        { title: this.$t('label.spla.directory.status'), dataIndex: 'status' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'count' },
        { title: this.$t('label.spla.directory.last.read'), dataIndex: 'readat' }
      ]
    }
  },
  created () {
    this.load()
    this.loadMode()
    callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
      this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
    })
  },
  methods: {
    dateTime,
    num,
    emptyForm () {
      return { id: '', domainid: undefined, tenantid: '', groupid: '', groupname: '', productkeys: 'rds.sal', enabled: true }
    },
    current (record) {
      return record.laststatus === 'ok' && record.lastday === today() && record.lastcount !== undefined && record.lastcount !== null
    },
    load () {
      this.loading = true
      this.error = ''
      const p = {}
      if (this.domainid) p.domainid = this.domainid
      callAPI('listSplaDirectorySources', p).then(json => {
        this.rows = listOf(json, 'listSplaDirectorySources', 'spladirectorysource')
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    loadMode () {
      callAPI('listConfigurations', { name: 'licensing.directory.mode' }).then(json => {
        const c = listOf(json, 'listConfigurations', 'configuration').find(x => x.name === 'licensing.directory.mode')
        this.live = !!c && String(c.value).trim().toLowerCase() === 'live'
      }).catch(() => { this.live = false })
    },
    openForm (record) {
      this.formError = ''
      this.form = record
        ? { id: record.id, domainid: record.domainid, tenantid: record.tenantid, groupid: record.groupid, groupname: record.groupname || '', productkeys: record.productkeys, enabled: record.enabled }
        : this.emptyForm()
      this.formOpen = true
    },
    save () {
      const f = this.form
      const p = { tenantid: f.tenantid.trim(), groupid: f.groupid.trim(), groupname: f.groupname, productkeys: f.productkeys, enabled: f.enabled }
      let api = 'createSplaDirectorySource'
      if (f.id) {
        api = 'updateSplaDirectorySource'
        p.id = f.id
      } else {
        p.domainid = f.domainid
      }
      this.saving = true
      this.formError = ''
      postAPI(api, p).then(() => { this.formOpen = false; this.load() }).catch(e => { this.formError = errText(e) }).finally(() => { this.saving = false })
    },
    remove (record) {
      this.$confirm({
        title: this.$t('label.delete'),
        content: this.$t('label.spla.directory.confirm.delete'),
        onOk: () => postAPI('deleteSplaDirectorySource', { id: record.id }).then(() => this.load()).catch(e => { this.error = errText(e) })
      })
    },
    test (record) {
      this.error = ''
      this.note = ''
      postAPI('testSplaDirectorySource', { id: record.id }).then(json => {
        const r = json && json.testspladirectorysourceresponse
        if (r && r.status === 'ok') {
          this.note = this.$t('label.spla.directory.test.result', { count: r.count })
        } else {
          this.error = this.$t('label.spla.directory.test.failed', { error: (r && r.errorclass) || '' })
        }
      }).catch(e => { this.error = errText(e) })
    },
    readAll () {
      this.readingAll = true
      this.error = ''
      const p = {}
      if (this.domainid) p.domainid = this.domainid
      postAPI('refreshSplaUserCounts', p).then(json => {
        const r = (json && json.refreshsplausercountsresponse) || {}
        this.note = this.$t('label.spla.directory.read.done', { sources: r.sources || 0, ok: r.ok || 0, failed: r.failed || 0 })
        this.load()
      }).catch(e => { this.error = errText(e) }).finally(() => { this.readingAll = false })
    },
    openCounts (record) {
      this.counts = []
      this.countsError = ''
      this.countsOpen = true
      this.countsLoading = true
      callAPI('listSplaUserCounts', { id: record.id }).then(json => {
        this.counts = listOf(json, 'listSplaUserCounts', 'splausercount')
      }).catch(e => { this.countsError = errText(e) }).finally(() => { this.countsLoading = false })
    },
    openCreds () {
      this.credsError = ''
      this.creds = { clientid: '', clientsecret: '' }
      this.credsOpen = true
      postAPI('updateSplaDirectoryCredentials', {}).then(json => {
        const r = (json && json.updatespladirectorycredentialsresponse) || {}
        this.creds.clientid = r.clientid || ''
        this.secretSet = !!r.secretset
      }).catch(e => { this.credsError = errText(e) })
    },
    saveCreds () {
      const p = {}
      if (this.creds.clientid) p.clientid = this.creds.clientid.trim()
      if (this.creds.clientsecret) p.clientsecret = this.creds.clientsecret
      this.savingCreds = true
      this.credsError = ''
      postAPI('updateSplaDirectoryCredentials', p).then(() => {
        this.creds.clientsecret = ''
        this.credsOpen = false
        this.note = this.$t('label.spla.directory.creds.saved')
      }).catch(e => { this.credsError = errText(e) }).finally(() => { this.savingCreds = false })
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
.disabled { color: #bbb; cursor: not-allowed; }
</style>
