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
  <div class="spla-assignments">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.assignments') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-input v-model:value="f.productkey" allow-clear :placeholder="$t('label.spla.key')" style="width: 180px" @press-enter="load" />
        <a-select v-if="admin" v-model:value="f.domainid" allow-clear show-search option-filter-prop="label" :placeholder="$t('label.domain')" style="width: 220px" :options="domains" @change="load" />
        <a-select v-model:value="f.reason" allow-clear :placeholder="$t('label.spla.reason')" style="width: 150px" :options="reasonOptions" @change="load" />
        <a-checkbox v-model:checked="f.includeended" @change="load">{{ $t('label.spla.include.ended') }}</a-checkbox>
        <a-button @click="load"><reload-outlined /></a-button>
        <span class="spacer" />
        <a-button v-if="canWrite" type="primary" @click="openForm"><plus-outlined /> {{ $t('label.spla.assignment.add') }}</a-button>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-table size="small" row-key="id" :loading="loading" :columns="columns" :data-source="rows" :pagination="{ pageSize: 20, showSizeChanger: false }" :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'subject'">
            <span v-if="record.vmname">{{ record.vmname }}</span>
            <span v-else>{{ record.domain }}</span>
            <a-tooltip :title="record.vmid || record.domainid"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'reason'">
            <a-tag :color="text === 'declared' ? 'blue' : 'orange'">{{ text }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'counts'">
            <a-tag :color="record.report ? 'green' : 'default'">{{ $t('label.spla.report') }}</a-tag>
            <a-tag :color="record.bill ? 'green' : 'default'">{{ $t('label.spla.bill') }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a v-if="canWrite && (!record.validto)" @click="end(record)">{{ $t('label.spla.assignment.end') }}</a>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-modal v-model:visible="formOpen" :title="$t('label.spla.assignment.add')" width="640px" :confirm-loading="saving" :ok-text="$t('label.save')" @ok="save">
      <a-alert v-if="formError" type="error" show-icon :message="formError" style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-form-item :label="$t('label.spla.kind')">
          <a-radio-group v-model:value="form.kind" button-style="solid">
            <a-radio-button value="declared">{{ $t('label.spla.declaration') }}</a-radio-button>
            <a-radio-button value="exemption">{{ $t('label.spla.exemption') }}</a-radio-button>
          </a-radio-group>
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="12"><a-form-item :label="$t('label.spla.key')"><a-input v-model:value="form.productkey" placeholder="win.vm.core2" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item :label="$t('label.spla.scope')"><a-radio-group v-model:value="form.scope"><a-radio value="vm">VM</a-radio><a-radio value="domain">{{ $t('label.domain') }}</a-radio></a-radio-group></a-form-item></a-col>
        </a-row>
        <a-form-item v-if="form.scope === 'domain'" :label="$t('label.domain')"><a-select v-model:value="form.domainid" show-search option-filter-prop="label" :options="domains" /></a-form-item>
        <a-form-item v-else :label="$t('label.vm')">
          <a-select v-model:value="form.vmid" show-search :filter-option="false" :options="vms" :placeholder="$t('label.spla.vm.search')" @search="searchVms" />
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="8" v-if="form.kind === 'exemption'"><a-form-item :label="$t('label.spla.reason')"><a-select v-model:value="form.reason" :options="exemptionReasons" /></a-form-item></a-col>
          <a-col :span="8" v-if="form.kind === 'declared'"><a-form-item :label="$t('label.spla.quantity')" :extra="$t('label.spla.quantity.text')"><a-input v-model:value="form.quantity" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.spla.valid.from')"><a-input v-model:value="form.validfrom" type="date" /></a-form-item></a-col>
          <a-col :span="8" v-if="form.kind === 'exemption'"><a-form-item :label="$t('label.spla.sa.end')"><a-input v-model:value="form.saenddate" type="date" /></a-form-item></a-col>
        </a-row>
        <a-form-item :label="$t('label.spla.agreement')"><a-input v-model:value="form.agreementref" /></a-form-item>
        <a-form-item :label="$t('label.spla.note')"><a-textarea v-model:value="form.note" :rows="2" /></a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText, REASONS } from './util'

export default {
  name: 'SplaAssignments',
  data () {
    return {
      rows: [],
      loading: false,
      error: '',
      domains: [],
      vms: [],
      f: { productkey: '', domainid: undefined, reason: undefined, includeended: false },
      formOpen: false,
      saving: false,
      formError: '',
      form: this.emptyForm(),
      reasonOptions: REASONS.map(value => ({ value })),
      exemptionReasons: REASONS.filter(r => r !== 'declared').map(value => ({ value }))
    }
  },
  computed: {
    admin () {
      return this.$store.getters.userInfo.roletype === 'Admin'
    },
    canWrite () {
      return 'createSplaAssignment' in this.$store.getters.apis
    },
    columns () {
      return [
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.spla.subject'), dataIndex: 'subject' },
        { title: this.$t('label.spla.reason'), dataIndex: 'reason' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'quantity' },
        { title: this.$t('label.spla.counts'), dataIndex: 'counts' },
        { title: this.$t('label.spla.valid.from'), dataIndex: 'validfrom' },
        { title: this.$t('label.spla.valid.to'), dataIndex: 'validto' },
        { title: this.$t('label.spla.sa.end'), dataIndex: 'saenddate' },
        ...(this.admin ? [{ title: this.$t('label.spla.note'), dataIndex: 'note', ellipsis: true }] : []),
        { title: '', dataIndex: 'actions' }
      ]
    }
  },
  created () {
    this.load()
    if (this.admin) {
      callAPI('listDomains', { listall: true, details: 'min' }).then(json => {
        this.domains = listOf(json, 'listDomains', 'domain').map(d => ({ value: d.id, label: d.path || d.name }))
      })
    }
  },
  methods: {
    emptyForm () {
      return { kind: 'declared', productkey: '', scope: 'vm', vmid: undefined, domainid: undefined, quantity: '', reason: 'byol_lm', validfrom: '', saenddate: '', agreementref: '', note: '' }
    },
    load () {
      this.loading = true
      this.error = ''
      const p = { includeended: this.f.includeended }
      if (this.f.productkey) p.productkey = this.f.productkey
      if (this.f.domainid) p.domainid = this.f.domainid
      if (this.f.reason) p.reason = this.f.reason
      callAPI('listSplaAssignments', p).then(json => {
        this.rows = listOf(json, 'listSplaAssignments', 'splaassignment')
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    openForm () {
      this.form = this.emptyForm()
      this.formError = ''
      this.formOpen = true
    },
    searchVms (q) {
      if (!q || q.length < 2) return
      callAPI('listVirtualMachines', { keyword: q, listall: true, details: 'min', pagesize: 20 }).then(json => {
        this.vms = listOf(json, 'listVirtualMachines', 'virtualmachine').map(v => ({ value: v.id, label: v.name + ' (' + (v.domain || '') + ')' }))
      })
    },
    save () {
      const f = this.form
      const p = { productkey: f.productkey, scope: f.scope }
      if (f.scope === 'vm') p.vmid = f.vmid
      else p.domainid = f.domainid
      p.reason = f.kind === 'declared' ? 'declared' : f.reason
      ;['quantity', 'validfrom', 'saenddate', 'agreementref', 'note'].forEach(k => { if (f[k]) p[k] = f[k] })
      this.saving = true
      this.formError = ''
      postAPI('createSplaAssignment', p).then(() => { this.formOpen = false; this.load() }).catch(e => { this.formError = errText(e) }).finally(() => { this.saving = false })
    },
    end (record) {
      this.$confirm({
        title: this.$t('label.spla.assignment.end'),
        content: this.$t('label.spla.assignment.end.text'),
        onOk: () => postAPI('endSplaAssignment', { id: record.id }).then(() => this.load()).catch(e => { this.error = errText(e) })
      })
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
</style>
