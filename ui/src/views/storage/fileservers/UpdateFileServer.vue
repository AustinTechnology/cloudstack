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
      <a-form-item name="description" :label="$t('label.description')">
        <a-input v-model:value="form.description" />
      </a-form-item>
      <a-form-item name="dnsservers" :label="$t('label.fileserver.dnsservers')">
        <a-input v-model:value="form.dnsservers" />
        <div class="hint">{{ $t('label.fileserver.dnsservers.hint') }}</div>
      </a-form-item>
      <a-form-item name="allowedcidrs" :label="$t('label.fileserver.allowedcidrs')">
        <a-input v-model:value="form.allowedcidrs" />
        <div class="hint">{{ $t('label.fileserver.allowedcidrs.hint') }}</div>
      </a-form-item>
      <div class="hint">{{ $t('message.fileserver.update.fixed') }}</div>
      <div :span="24" class="action-button">
        <a-button @click="$emit('close-action')">{{ $t('label.cancel') }}</a-button>
        <a-button type="primary" :loading="loading" @click="submit">{{ $t('label.ok') }}</a-button>
      </div>
    </a-form>
  </div>
</template>

<script>
import { ref, reactive } from 'vue'
import { postAPI } from '@/api'
import { validDnsServers, validCidrs } from './fileServerModel'

export default {
  name: 'UpdateFileServer',
  props: { resource: { type: Object, required: true } },
  inject: ['parentFetchData'],
  data () { return { loading: false } },
  created () {
    this.formRef = ref()
    const r = this.resource
    this.form = reactive({ description: r.description || '', dnsservers: r.dnsservers || '', allowedcidrs: r.allowedcidrs || '' })
    this.rules = {
      dnsservers: [{ validator: async (rule, v) => validDnsServers(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.dnsservers.invalid')) }],
      allowedcidrs: [{ validator: async (rule, v) => validCidrs(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.cidrs.invalid')) }]
    }
  },
  methods: {
    submit (e) {
      if (e && e.preventDefault) e.preventDefault()
      if (this.loading) return
      this.formRef.value.validate().then(() => {
        const params = { id: this.resource.id, description: this.form.description, dnsservers: this.form.dnsservers }
        if (this.form.allowedcidrs) params.allowedcidrs = this.form.allowedcidrs
        this.loading = true
        postAPI('updateFileServer', params).then(() => {
          this.$message.success(this.$t('message.fileserver.updated'))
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
@media (min-width: 700px) { .form-layout { width: 520px; } }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
</style>
