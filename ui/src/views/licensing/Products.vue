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
  <div class="spla-products">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.products') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-select
v-model:value="family"
allow-clear
:placeholder="$t('label.spla.family')"
style="width: 160px"
:options="familyOptions"
@change="load" />
        <a-checkbox v-model:checked="includeEnded" @change="load">{{ $t('label.spla.include.ended') }}</a-checkbox>
        <span class="spacer" />
        <a-button @click="openImport"><cloud-download-outlined /> {{ $t('label.spla.import.seed') }}</a-button>
        <a-button v-if="canCreate" type="primary" @click="openForm(null)"><plus-outlined /> {{ $t('label.spla.product.new') }}</a-button>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-table
        size="small"
        row-key="id"
        :loading="loading"
        :columns="columns"
        :data-source="rows"
        :pagination="{ pageSize: 20, showSizeChanger: false }"
        :scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'productkey'"><strong>{{ text }}</strong> <a-tag>v{{ record.version }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'rules'">{{ rules(record) }}</template>
          <template v-else-if="column.dataIndex === 'flags'">
            <a-tag v-if="record.reportable" color="blue">{{ $t('label.spla.reportable') }}</a-tag>
            <a-tag v-if="record.billable" color="green">{{ $t('label.spla.billable') }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'state'">
            <a-tag :color="record.state === 'retired' ? 'default' : 'green'">{{ text }}</a-tag>
            <a-tooltip v-if="record.frozen" :title="$t('label.spla.frozen.text')"><lock-outlined /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a-space v-if="record.latest && canCreate">
              <a @click="openForm(record)">{{ $t('label.edit') }}</a>
              <a v-if="record.state !== 'retired'" @click="retire(record)">{{ $t('label.spla.retire') }}</a>
            </a-space>
          </template>
        </template>
      </a-table>
    </a-card>

    <a-modal
v-model:visible="formOpen"
:title="editing ? $t('label.spla.product.edit') + ' ' + editing.productkey : $t('label.spla.product.new')"
width="760px"
      :confirm-loading="saving"
:ok-text="$t('label.save')"
@ok="save">
      <a-alert v-if="editing" type="info" show-icon :message="$t('label.spla.version.rule')" style="margin-bottom: 12px" />
      <a-alert v-if="formError" type="error" show-icon :message="formError" style="margin-bottom: 12px" />
      <a-form layout="vertical">
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.spla.key')"><a-input v-model:value="form.productkey" :disabled="!!editing" placeholder="sql.std.core" /></a-form-item></a-col>
          <a-col :span="16"><a-form-item :label="$t('label.name')"><a-input v-model:value="form.name" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="6"><a-form-item :label="$t('label.spla.family')"><a-select v-model:value="form.family" :options="familyOptions" :disabled="!!editing" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.unit')"><a-select v-model:value="form.unit" :options="unitOptions" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.basis')"><a-select v-model:value="form.basis" :options="basisOptions" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.edition')"><a-select v-model:value="form.edition" allow-clear :options="[{ value: 'std' }, { value: 'dc' }]" /></a-form-item></a-col>
        </a-row>
        <a-form-item :label="$t('label.spla.assign.scope')" :extra="$t('label.spla.assign.scope.text')"><a-input v-model:value="form.assignscope" placeholder="os_class:windows_server" /></a-form-item>
        <a-row :gutter="12">
          <a-col :span="5"><a-form-item :label="$t('label.spla.min.vm')"><a-input v-model:value="form.minpervm" /></a-form-item></a-col>
          <a-col :span="5"><a-form-item :label="$t('label.spla.min.processor')"><a-input v-model:value="form.minperprocessor" /></a-form-item></a-col>
          <a-col :span="5"><a-form-item :label="$t('label.spla.min.host')"><a-input v-model:value="form.minperhost" /></a-form-item></a-col>
          <a-col :span="4"><a-form-item :label="$t('label.spla.pack')"><a-input v-model:value="form.packsize" /></a-form-item></a-col>
          <a-col :span="5"><a-form-item :label="$t('label.spla.oses')"><a-input v-model:value="form.osespersset" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="6"><a-form-item :label="$t('label.spla.vm.state')"><a-select v-model:value="form.vmstatebasis" :options="[{ value: 'allocated' }, { value: 'running' }]" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.weighting')"><a-select v-model:value="form.dayweighting" :options="[{ value: 'none' }, { value: 'hours' }]" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.report.basis')"><a-select v-model:value="form.reportbasis" :options="periodOptions" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item :label="$t('label.spla.billing.basis')"><a-select v-model:value="form.billingbasis" allow-clear :options="periodOptions" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.spla.meter')"><a-input v-model:value="form.meterkey" placeholder="spla.sql.std.pack2" /></a-form-item></a-col>
          <a-col :span="4"><a-form-item :label="$t('label.spla.divisor')"><a-input v-model:value="form.meterdivisor" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.spla.implies')"><a-input v-model:value="form.implieskey" /></a-form-item></a-col>
          <a-col :span="4"><a-form-item :label="$t('label.spla.flags')">
            <a-checkbox v-model:checked="form.reportable">{{ $t('label.spla.reportable') }}</a-checkbox>
            <a-checkbox v-model:checked="form.billable">{{ $t('label.spla.billable') }}</a-checkbox>
          </a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.spla.part.number')"><a-input v-model:value="form.splapartnumber" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.spla.part.description')"><a-input v-model:value="form.spladescription" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.spla.valid.from')" :extra="$t('label.spla.valid.from.text')"><a-input v-model:value="form.validfrom" type="date" /></a-form-item></a-col>
        </a-row>
      </a-form>
    </a-modal>

    <a-modal v-model:visible="importOpen" :title="$t('label.spla.import.seed')" width="760px" :footer="null">
      <a-alert type="info" show-icon :message="$t('label.spla.import.text')" style="margin-bottom: 12px" />
      <a-table
size="small"
row-key="rk"
:pagination="false"
:columns="importColumns"
:data-source="importRows"
:loading="importing" />
      <div style="margin-top: 12px; text-align: right">
        <a-button type="primary" :loading="importing" :disabled="!importRows.some(r => r.action === 'would create')" @click="applyImport">{{ $t('label.spla.import.apply') }}</a-button>
      </div>
    </a-modal>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { listOf, errText } from './util'

const EMPTY = () => ({
  productkey: '',
  name: '',
  family: 'sql',
  unit: 'core',
  basis: 'vm_vcpu',
  assignscope: '',
  edition: undefined,
  minpervm: '',
  minperprocessor: '',
  minperhost: '',
  packsize: '',
  osespersset: '',
  vmstatebasis: 'running',
  dayweighting: 'none',
  reportbasis: 'any_day',
  billingbasis: undefined,
  meterkey: '',
  meterdivisor: '1',
  implieskey: '',
  reportable: true,
  billable: false,
  splapartnumber: '',
  spladescription: '',
  validfrom: ''
})

export default {
  name: 'SplaProducts',
  data () {
    return {
      rows: [],
      loading: false,
      error: '',
      family: undefined,
      includeEnded: false,
      formOpen: false,
      editing: null,
      form: EMPTY(),
      saving: false,
      formError: '',
      importOpen: false,
      importing: false,
      importRows: [],
      familyOptions: ['windows', 'sql', 'rds', 'office', 'app'].map(value => ({ value })),
      unitOptions: ['core', 'user', 'processor', 'vm'].map(value => ({ value })),
      basisOptions: ['vm_vcpu', 'host_core', 'user_count', 'declared_qty'].map(value => ({ value })),
      periodOptions: ['any_day', 'last_day', 'peak', 'average'].map(value => ({ value }))
    }
  },
  computed: {
    canCreate () {
      return 'createSplaProduct' in this.$store.getters.apis
    },
    columns () {
      return [
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.spla.rules'), dataIndex: 'rules' },
        { title: this.$t('label.spla.flags'), dataIndex: 'flags' },
        { title: this.$t('label.spla.meter'), dataIndex: 'meterkey' },
        { title: this.$t('label.spla.valid.from'), dataIndex: 'validfrom' },
        { title: this.$t('label.spla.valid.to'), dataIndex: 'validto' },
        { title: this.$t('label.state'), dataIndex: 'state' },
        { title: '', dataIndex: 'actions' }
      ]
    },
    importColumns () {
      return [
        { title: this.$t('label.spla.kind'), dataIndex: 'kind', width: 110 },
        { title: this.$t('label.spla.key'), dataIndex: 'key' },
        { title: this.$t('label.spla.action'), dataIndex: 'action', width: 130 },
        { title: this.$t('label.details'), dataIndex: 'detail' }
      ]
    }
  },
  created () {
    this.load()
  },
  methods: {
    rules (r) {
      const bits = [r.basis, r.assignscope]
      if (r.minpervm) bits.push('min/VM ' + r.minpervm)
      if (r.minperprocessor) bits.push('min/proc ' + r.minperprocessor)
      if (r.minperhost) bits.push('min/host ' + r.minperhost)
      if (r.packsize) bits.push('pack ' + r.packsize)
      bits.push(r.vmstatebasis + (r.dayweighting === 'hours' ? ', hours' : ''))
      bits.push('report ' + r.reportbasis + (r.billingbasis ? ', bill ' + r.billingbasis : ''))
      return bits.join(' · ')
    },
    load () {
      this.loading = true
      this.error = ''
      callAPI('listSplaProducts', { includeended: this.includeEnded, family: this.family }).then(json => {
        this.rows = listOf(json, 'listSplaProducts', 'splaproduct')
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    openForm (record) {
      this.editing = record
      this.formError = ''
      this.form = EMPTY()
      if (record) {
        Object.keys(this.form).forEach(k => {
          if (record[k] !== undefined && record[k] !== null) this.form[k] = record[k]
        })
        this.form.validfrom = ''
      }
      this.formOpen = true
    },
    save () {
      this.saving = true
      this.formError = ''
      const params = {}
      Object.keys(this.form).forEach(k => {
        const v = this.form[k]
        if (v !== '' && v !== undefined && v !== null) params[k] = v
      })
      let call
      if (this.editing) {
        params.id = this.editing.id
        delete params.productkey
        delete params.family
        call = postAPI('updateSplaProduct', params)
      } else {
        call = postAPI('createSplaProduct', params)
      }
      call.then(() => { this.formOpen = false; this.load() }).catch(e => { this.formError = errText(e) }).finally(() => { this.saving = false })
    },
    retire (record) {
      this.$confirm({
        title: this.$t('label.spla.retire') + ' ' + record.productkey,
        content: this.$t('label.spla.retire.text'),
        onOk: () => postAPI('retireSplaProduct', { id: record.id }).then(() => this.load()).catch(e => { this.error = errText(e) })
      })
    },
    runImport (dryrun) {
      this.importing = true
      return postAPI('importSplaCatalogue', { dryrun }).then(json => {
        this.importRows = listOf(json, 'importSplaCatalogue', 'splaseedresult').map((r, i) => ({ ...r, rk: i }))
      }).catch(e => { this.error = errText(e) }).finally(() => { this.importing = false })
    },
    openImport () {
      this.importOpen = true
      this.importRows = []
      this.runImport(true)
    },
    applyImport () {
      this.runImport(false).then(() => this.load())
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
</style>
