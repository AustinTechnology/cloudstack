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
      <a-alert type="info" showIcon :message="$t('message.unifios.cluster.register')" style="margin-bottom: 12px" />
      <a-form-item name="name" :label="$t('label.name')"><a-input v-model:value="form.name" :maxlength="64" /></a-form-item>
      <a-form-item name="kubernetesclusterid" :label="$t('label.unifios.cks')">
        <a-select
v-model:value="form.kubernetesclusterid"
showSearch
optionFilterProp="label"
:loading="clusterLoading"
          :options="clusters.map(c => ({ value: c.id, label: c.name }))"
@change="onCluster" />
      </a-form-item>
      <a-form-item name="ingressipaddressid" :label="$t('label.unifios.ingress.ip')">
        <a-select
v-model:value="form.ingressipaddressid"
showSearch
optionFilterProp="label"
:loading="ipLoading"
          :options="ips.map(i => ({ value: i.id, label: i.ipaddress + (i.vpcname ? ' (' + i.vpcname + ')' : '') }))" />
        <div class="hint">{{ $t('message.unifios.ingress.ip.hint') }}</div>
      </a-form-item>
      <a-row :gutter="16">
        <a-col :span="12"><a-form-item name="stunportstart" :label="$t('label.unifios.stun.start')"><a-input-number v-model:value="form.stunportstart" :min="1024" :max="65535" style="width: 100%" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item name="stunportend" :label="$t('label.unifios.stun.end')"><a-input-number v-model:value="form.stunportend" :min="1024" :max="65535" style="width: 100%" /></a-form-item></a-col>
      </a-row>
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

// Registers a Running CKS cluster (DESIGN 3.1, 7.4). The bootstrap runs on the server with the CKS login, once. The ingress IP list
// is every public IP in the cluster's zone, since the design needs one in the cluster's VPC and the cluster response does not say which.
export default {
  name: 'RegisterUniFiOSCluster',
  props: { resource: { type: Object, default: () => ({}) } },
  inject: ['parentFetchData'],
  emits: ['close-action'],
  data () {
    return { loading: false, clusters: [], clusterLoading: false, ips: [], ipLoading: false }
  },
  created () {
    this.formRef = ref()
    this.form = reactive({ name: '', kubernetesclusterid: undefined, ingressipaddressid: undefined, stunportstart: undefined, stunportend: undefined })
    this.rules = {
      name: [{ required: true, message: this.$t('label.required') }],
      kubernetesclusterid: [{ required: true, message: this.$t('label.required') }],
      ingressipaddressid: [{ required: true, message: this.$t('label.required') }],
      stunportstart: [{ required: true, type: 'number', message: this.$t('label.required') }],
      stunportend: [{ required: true, type: 'number', message: this.$t('label.required') }]
    }
    this.clusterLoading = true
    getAPI('listKubernetesClusters', { listall: true, state: 'Running' }).then(json => {
      this.clusters = asArray(json.listkubernetesclustersresponse.kubernetescluster)
    }).finally(() => { this.clusterLoading = false })
  },
  methods: {
    onCluster (id) {
      const c = this.clusters.find(x => x.id === id)
      this.form.ingressipaddressid = undefined
      this.ips = []
      if (!c) return
      this.ipLoading = true
      getAPI('listPublicIpAddresses', { listall: true, zoneid: c.zoneid, allocatedonly: true }).then(json => {
        this.ips = asArray(json.listpublicipaddressesresponse.publicipaddress)
      }).finally(() => { this.ipLoading = false })
    },
    submit (e) {
      if (e && e.preventDefault) e.preventDefault()
      if (this.loading) return
      this.formRef.value.validate().then(() => {
        this.loading = true
        postAPI('registerUniFiOSCluster', { ...this.form }).then(() => {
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
@media (min-width: 700px) { .form-layout { width: 560px; } }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.action-button { text-align: right; }
.action-button button + button { margin-left: 8px; }
</style>
