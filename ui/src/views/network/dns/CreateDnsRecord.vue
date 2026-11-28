// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

<template>
  <div class="form-layout" v-ctrl-enter="handleSubmit">
    <a-spin :spinning="loading">
      <a-form
        ref="formRef"
        :model="form"
        :rules="rules"
        layout="vertical"
        @finish="handleSubmit">

        <a-form-item name="name" ref="name">
          <template #label>
            <tooltip-label
              :title="$t('label.name')"
              :tooltip="$t('label.dns.record.name.tooltip')" />
          </template>
          <a-input
            :disabled="!!record"
            v-model:value="form.name"
            :placeholder="$t('placeholder.dns.record.name')"
            v-focus="true" />
        </a-form-item>

        <a-form-item name="type" ref="type">
          <template #label>
            <tooltip-label
              :title="$t('label.type')"
              :tooltip="$t('label.dns.record.type.tooltip')" />
          </template>
          <a-select
            :disabled="!!record"
            v-model:value="form.type"
            :placeholder="$t('placeholder.dns.record.type')"
            showSearch>
            <a-select-option
              v-for="rtype in recordTypes"
              :key="rtype"
              :value="rtype">
              {{ rtype }}
            </a-select-option>
          </a-select>
        </a-form-item>

        <a-form-item v-if="resource.provider === 'Cloudflare' || record" name="value" :label="$t('label.contents')" :rules="[{ required: true }]">
          <a-input v-model:value="form.value" />
        </a-form-item>
        <a-form-item v-else name="contents" ref="contents">
          <template #label>
            <tooltip-label
              :title="$t('label.contents')"
              :tooltip="$t('label.dns.record.contents.tooltip')" />
          </template>
          <a-select
            v-model:value="form.contents"
            mode="tags"
            :placeholder="$t('placeholder.dns.record.contents')"
            style="width: 100%"
            :token-separators="[',']" />
        </a-form-item>

        <a-form-item name="ttl" ref="ttl">
          <template #label>
            <tooltip-label
              :title="$t('label.ttl')"
              :tooltip="$t('label.dns.record.ttl.tooltip')" />
          </template>
          <a-select v-if="isCloudflare" v-model:value="ttlMode" :disabled="isProxied" style="width: 100%">
            <a-select-option value="auto">{{ $t('label.dns.ttl.auto') }}</a-select-option>
            <a-select-option value="manual">{{ $t('label.dns.ttl.manual') }}</a-select-option>
          </a-select>
          <div v-if="isProxied" class="ttl-note">{{ $t('message.dns.ttl.proxied') }}</div>
          <a-input-number
            v-if="!isCloudflare || (ttlMode === 'manual' && !isProxied)"
            v-model:value="form.ttl"
            :min="isCloudflare ? 2 : 1"
            :max="2147483647"
            style="width: 100%" />
        </a-form-item>

        <div class="action-button">
          <a-button @click="$emit('close-action')">
            {{ $t('label.cancel') }}
          </a-button>
          <a-button
            type="primary"
            :loading="loading"
            htmlType="submit">
            {{ $t('label.ok') }}
          </a-button>
        </div>
      </a-form>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'
import TooltipLabel from '@/components/widgets/TooltipLabel'

export default {
  name: 'CreateDnsRecord',
  components: {
    TooltipLabel
  },
  props: {
    record: { type: Object, default: null },
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      loading: false,
      ttlMode: 'auto',
      form: {
        name: '',
        type: 'A',
        contents: [],
        ttl: 3600
      },
      rules: {},
      recordTypes: ['A', 'AAAA', 'CNAME', 'MX', 'TXT', 'SRV', 'PTR', 'NS']
    }
  },
  computed: {
    isCloudflare () { return this.resource.provider === 'Cloudflare' },
    isProxied () { return this.isCloudflare && this.record?.proxied === true }
  },
  watch: {
    ttlMode (mode) {
      if (mode === 'manual' && this.form.ttl === 1) this.form.ttl = 3600
    }
  },
  created () {
    if (this.record) {
      Object.assign(this.form, { name: this.record.name, type: this.record.type, value: this.record.contents[0], ttl: this.record.ttl })
    } else if (this.resource.provider === 'Cloudflare') {
      this.form.ttl = 1 // Cloudflare automatic TTL
    }
    if (this.isCloudflare && this.form.ttl !== 1 && !this.isProxied) this.ttlMode = 'manual'
    this.rules = {
      name: [{ required: true, message: this.$t('message.error.required.input') }],
      type: [{ required: true, message: this.$t('message.error.required.input') }],
      contents: [{ required: true, type: 'array', min: 1, message: this.$t('message.error.required.input') }],
      ttl: [
        { required: true, message: this.$t('message.error.required.input') },
        { type: 'number', validator: this.validateNumber }
      ]
    }
  },
  methods: {
    async handleSubmit () {
      if (this.loading) return
      if (this.isCloudflare && this.ttlMode === 'auto') this.form.ttl = 1
      try {
        await this.$refs.formRef.validate()
      } catch (error) {
        if (error.errorFields && error.errorFields.length > 0) {
          this.$refs.formRef.scrollToField(error.errorFields[0].name)
        }
        return
      }
      this.loading = true
      try {
        const params = {
          dnszoneid: this.resource.id,
          name: this.form.name,
          type: this.form.type,
          contents: this.form.contents.join(','),
          ttl: this.form.ttl
        }
        // The update API defaults an omitted TTL to 3600; proxied records require Auto.
        if (this.isProxied) params.ttl = 1
        if (this.resource.provider === 'Cloudflare' || this.record) {
          delete params.contents
          params.value = this.form.value
        }
        const command = this.record ? 'updateDnsRecord' : 'createDnsRecord'
        if (this.record) params.externalid = this.record.externalid
        const response = await postAPI(command, params)
        const commandResponse = response[`${command.toLowerCase()}response`]
        const jobId = commandResponse ? commandResponse.jobid : undefined
        if (!jobId) {
          this.$notification.error({
            message: this.$t('message.request.failed'),
            description: `Failed to get job ID for ${command}`,
            duration: 0
          })
          this.loading = false
          return
        }
        this.$emit('close-action', { jobId, recordName: params.name })
      } catch (error) {
        this.$notification.error({
          message: this.$t('message.request.failed'),
          description: error?.response?.headers['x-description'] || error.message,
          duration: 0
        })
        this.loading = false
      }
    },
    async validateNumber (rule, value) {
      if (value && (isNaN(value) || value <= 0 || (this.isCloudflare && this.ttlMode === 'manual' && value === 1))) {
        return Promise.reject(this.$t('message.error.number'))
      }
      return Promise.resolve()
    }
  }
}
</script>

<style lang="less" scoped>
.form-layout {
  width: 80vw;
  @media (min-width: 600px) {
    width: 450px;
  }
}

.ttl-note { margin-top: 4px; }
.action-button {
  text-align: right;
  margin-top: 20px;
}
.action-button button {
  margin-left: 8px;
}
</style>
