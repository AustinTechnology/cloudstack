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
under the License. -->

<template>
  <div class="form-layout" v-ctrl-enter="submit">
    <a-form layout="vertical" :model="form" :ref="formRef" :rules="rules">
      <a-alert v-if="locked" type="info" showIcon :message="$t('message.unifios.offering.locked')" style="margin-bottom: 12px" />
      <a-row :gutter="16">
        <a-col :xs="24" :md="12">
          <a-form-item name="name" :label="$t('label.name')"><a-input v-model:value="form.name" :maxlength="64" /></a-form-item>
        </a-col>
        <a-col :xs="24" :md="12">
          <a-form-item name="displaytext" :label="$t('label.displaytext')"><a-input v-model:value="form.displaytext" :maxlength="255" /></a-form-item>
        </a-col>
      </a-row>
      <a-row :gutter="16">
        <a-col :xs="24" :md="12">
          <a-form-item name="meterkey" :label="$t('label.unifios.meterkey')">
            <a-input v-model:value="form.meterkey" :maxlength="32" :disabled="locked" />
          </a-form-item>
        </a-col>
        <a-col :xs="24" :md="12">
          <a-form-item name="pricemonthlyex" :label="$t('label.unifios.price.ex')">
            <a-input v-model:value="form.pricemonthlyex" :disabled="locked" addon-before="$" />
          </a-form-item>
        </a-col>
      </a-row>
      <a-row :gutter="16">
        <a-col :xs="24" :md="6"><a-form-item name="ramlimit" :label="$t('label.unifios.ramlimit')"><a-input-number v-model:value="form.ramlimit" :min="1" :disabled="locked" style="width: 100%" /></a-form-item></a-col>
        <a-col :xs="24" :md="6"><a-form-item name="ramrequest" :label="$t('label.unifios.ramrequest')"><a-input-number v-model:value="form.ramrequest" :min="1" :disabled="locked" style="width: 100%" /></a-form-item></a-col>
        <a-col :xs="24" :md="6"><a-form-item name="cpulimit" :label="$t('label.unifios.cpulimit')"><a-input-number v-model:value="form.cpulimit" :min="1" :disabled="locked" style="width: 100%" /></a-form-item></a-col>
        <a-col :xs="24" :md="6"><a-form-item name="cpurequest" :label="$t('label.unifios.cpurequest')"><a-input-number v-model:value="form.cpurequest" :min="1" :disabled="locked" style="width: 100%" /></a-form-item></a-col>
      </a-row>
      <a-row :gutter="16">
        <a-col :xs="24" :md="8"><a-form-item name="volumegb" :label="$t('label.unifios.volumegb')"><a-input-number v-model:value="form.volumegb" :min="1" :disabled="locked" style="width: 100%" /></a-form-item></a-col>
        <a-col :xs="24" :md="8"><a-form-item name="sortkey" :label="$t('label.unifios.sortkey')"><a-input-number v-model:value="form.sortkey" style="width: 100%" /></a-form-item></a-col>
        <a-col :xs="24" :md="8"><a-form-item name="active" :label="$t('label.active')"><a-switch v-model:checked="form.active" /></a-form-item></a-col>
      </a-row>
      <a-form-item name="domainids" :label="$t('label.unifios.domainids')">
        <a-select
v-model:value="form.domainids"
mode="multiple"
showSearch
optionFilterProp="label"
:loading="domainLoading"
          :options="domains.map(d => ({ value: d.id, label: d.path || d.name }))" />
        <div class="hint">{{ $t('message.unifios.offering.domains.hint') }}</div>
      </a-form-item>
      <div class="action-button">
        <a-button @click="$emit('close-action')">{{ $t('label.cancel') }}</a-button>
        <a-button type="primary" :loading="loading" @click="submit">{{ $t('label.ok') }}</a-button>
      </div>
    </a-form>
  </div>
</template>

<script>
import { ref, reactive } from 'vue'
import { getAPI, postAPI } from '@/api'
import { asArray } from './unifiosApi'

// One form for create, update and copy of a size (DESIGN 7.4). A size a controller uses (inuse) keeps its sizes, meter key and
// price read-only (core: "copy the offering instead"); copy opens the same form on a new offering, pre-filled.
export default {
  name: 'UniFiOSOfferingForm',
  props: {
    resource: { type: Object, default: () => ({}) },
    currentAction: { type: Object, default: () => ({}) }
  },
  inject: ['parentFetchData'],
  emits: ['close-action'],
  data () {
    return { loading: false, domains: [], domainLoading: false }
  },
  computed: {
    updating () { return this.currentAction.api === 'updateUniFiOSControllerOffering' },
    locked () { return this.updating && this.resource.inuse === true }
  },
  created () {
    this.formRef = ref()
    const r = this.updating || this.currentAction.copy ? this.resource : {}
    this.form = reactive({
      name: this.currentAction.copy ? (r.name || '') + '-copy' : (r.name || ''),
      displaytext: r.displaytext || '',
      meterkey: r.meterkey || '',
      pricemonthlyex: r.pricemonthlyex || '',
      ramlimit: r.ramlimit,
      ramrequest: r.ramrequest,
      cpulimit: r.cpulimit,
      cpurequest: r.cpurequest,
      volumegb: r.volumegb,
      sortkey: r.sortkey === undefined ? 100 : r.sortkey,
      active: r.active === undefined ? true : r.active,
      domainids: r.domainids ? String(r.domainids).split(',').filter(x => x) : []
    })
    this.rules = {
      name: [{ required: true, message: this.$t('label.required') }],
      meterkey: [{ required: true, message: this.$t('label.required') }],
      pricemonthlyex: [{ validator: async (rule, v) => /^\d+(\.\d{1,6})?$/.test(String(v || '')) ? Promise.resolve() : Promise.reject(this.$t('message.unifios.price.invalid')) }]
    }
    this.domainLoading = true
    getAPI('listDomains', { listall: true, details: 'min' }).then(json => { this.domains = asArray(json.listdomainsresponse.domain) }).finally(() => { this.domainLoading = false })
  },
  methods: {
    submit (e) {
      if (e && e.preventDefault) e.preventDefault()
      if (this.loading) return
      this.formRef.value.validate().then(() => {
        const f = this.form
        const params = { name: f.name, displaytext: f.displaytext, sortkey: f.sortkey, active: f.active, domainids: f.domainids.join(',') }
        if (!this.locked) {
          Object.assign(params, {
            meterkey: f.meterkey,
            pricemonthlyex: f.pricemonthlyex,
            ramlimit: f.ramlimit,
            ramrequest: f.ramrequest,
            cpulimit: f.cpulimit,
            cpurequest: f.cpurequest,
            volumegb: f.volumegb
          })
        }
        if (this.updating) params.id = this.resource.id
        this.loading = true
        postAPI(this.updating ? 'updateUniFiOSControllerOffering' : 'createUniFiOSControllerOffering', params).then(() => {
          this.parentFetchData()
          this.$emit('close-action')
        }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
      }).catch(() => {})
    }
  }
}
</script>

<style scoped>
.form-layout { width: 80vw; }
@media (min-width: 900px) { .form-layout { width: 720px; } }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.action-button { text-align: right; }
.action-button button + button { margin-left: 8px; }
</style>
