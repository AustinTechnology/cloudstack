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
      <div v-if="created">
        <a-alert type="warning" show-icon :message="$t('message.wireguard.config.once')" />
        <p style="margin-top: 12px" v-if="configs.length === 0">{{ $t('message.wireguard.no.running.vpn') }}</p>
        <p style="margin-top: 12px" v-for="item in configs" :key="item.vpn.id">
          <a-button type="primary" @click="download(item)">
            <template #icon><download-outlined /></template>
            {{ $t('label.download.wireguard.config') }} ({{ item.vpn.publicip }})
          </a-button>
        </p>
        <p v-if="configs.length === 0">
          <a-button type="primary" @click="downloadKey">
            <template #icon><download-outlined /></template>
            {{ $t('label.download.wireguard.private.key') }}
          </a-button>
        </p>
        <div class="action-button">
          <a-button type="primary" @click="closeAction">{{ $t('label.done') }}</a-button>
        </div>
      </div>
      <a-form
v-else
ref="formRef"
:model="form"
:rules="rules"
layout="vertical"
@finish="handleSubmit">
        <a-form-item name="username" ref="username">
          <template #label>
            <tooltip-label :title="$t('label.username')" :tooltip="apiParams.username?.description" />
          </template>
          <a-input v-model:value="form.username" v-focus="true" />
        </a-form-item>
        <a-form-item name="method" ref="method" :label="$t('label.vpn.user.authentication')">
          <a-radio-group v-model:value="form.method" button-style="solid">
            <a-radio-button value="wireguard" :disabled="!keysInBrowser">{{ $t('label.wireguard.key') }}</a-radio-button>
            <a-radio-button value="password">{{ $t('label.password') }}</a-radio-button>
          </a-radio-group>
          <div v-if="form.method === 'wireguard'" style="margin-top: 6px">{{ $t('message.wireguard.key.in.browser') }}</div>
        </a-form-item>
        <a-form-item v-if="form.method === 'password'" name="password" ref="password">
          <template #label>
            <tooltip-label :title="$t('label.password')" :tooltip="apiParams.password?.description" />
          </template>
          <a-input-password v-model:value="form.password" />
        </a-form-item>
        <template v-if="!isUser">
          <a-form-item name="domainid" ref="domainid">
            <template #label>
              <tooltip-label :title="$t('label.domain')" :tooltip="apiParams.domainid?.description" />
            </template>
            <a-select v-model:value="form.domainid" showSearch optionFilterProp="label" allowClear :loading="fetchingDomains">
              <a-select-option v-for="d in domains" :key="d.id" :value="d.id" :label="d.path || d.name">{{ d.path || d.name }}</a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item name="account" ref="account">
            <template #label>
              <tooltip-label :title="$t('label.account')" :tooltip="apiParams.account?.description" />
            </template>
            <a-input v-model:value="form.account" />
          </a-form-item>
        </template>
        <div class="action-button">
          <a-button @click="closeAction">{{ $t('label.cancel') }}</a-button>
          <a-button type="primary" :loading="loading" htmlType="submit">{{ $t('label.ok') }}</a-button>
        </div>
      </a-form>
    </a-spin>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import TooltipLabel from '@/components/widgets/TooltipLabel'
import { configFileName, downloadText, fetchWireGuardConfigs, generateWireGuardKeyPair, wireGuardSupported, withPrivateKey } from '@/utils/wireguard'

export default {
  name: 'AddVpnUser',
  components: { TooltipLabel },
  props: {
    resource: { type: Object, default: () => ({}) }
  },
  data () {
    return {
      loading: false,
      apiParams: {},
      keysInBrowser: false,
      form: { username: '', method: 'password', password: '', domainid: undefined, account: '' },
      rules: {},
      domains: [],
      fetchingDomains: false,
      created: null,
      privateKey: null,
      configs: []
    }
  },
  computed: {
    isUser () {
      return this.$store.getters.userInfo.roletype === 'User'
    }
  },
  created () {
    this.apiParams = this.$getApiParams('addVpnUser') || {}
    wireGuardSupported().then(ok => {
      this.keysInBrowser = ok
      if (ok) {
        this.form.method = 'wireguard'
      }
    })
    this.rules = {
      username: [{ required: true, message: this.$t('message.error.required.input') }],
      password: [{ required: true, message: this.$t('message.error.required.input') }]
    }
    if (!this.isUser) {
      this.fetchingDomains = true
      getAPI('listDomains', { listAll: true, details: 'min' }).then(json => {
        this.domains = json.listdomainsresponse.domain || []
      }).finally(() => { this.fetchingDomains = false })
    }
  },
  methods: {
    async handleSubmit () {
      if (this.loading) return
      try {
        await this.$refs.formRef.validate()
      } catch (error) {
        return
      }
      this.loading = true
      try {
        const params = { username: this.form.username.trim() }
        if (this.form.method === 'wireguard') {
          const pair = await generateWireGuardKeyPair()
          this.privateKey = pair.privateKey
          params.publickey = pair.publicKey
        } else {
          params.password = this.form.password
        }
        if (!this.isUser && this.form.account) {
          params.account = this.form.account.trim()
          params.domainid = this.form.domainid
        }
        const response = await postAPI('addVpnUser', params)
        await new Promise((resolve, reject) => {
          this.$pollJob({
            jobId: response.addvpnuserresponse.jobid,
            title: this.$t('label.add.vpn.user'),
            description: params.username,
            successMethod: result => { this.created = result.jobresult.vpnuser; resolve() },
            errorMethod: () => reject(new Error(this.$t('label.add.vpn.user'))),
            catchMessage: this.$t('error.fetching.async.job.result')
          })
        })
        this.$emit('refresh-data')
        if (this.form.method === 'password') {
          this.closeAction()
          return
        }
        this.configs = await fetchWireGuardConfigs(this.created).catch(() => [])
      } catch (error) {
        this.privateKey = null
        this.$notification.error({
          message: this.$t('message.request.failed'),
          description: error?.response?.headers?.['x-description'] || error.message,
          duration: 0
        })
      } finally {
        this.loading = false
      }
    },
    download (item) {
      downloadText(withPrivateKey(item.config, this.privateKey), configFileName(this.created, item.vpn))
    },
    downloadKey () {
      downloadText(this.privateKey + '\n', `${this.created.username}.key`)
    },
    closeAction () {
      this.privateKey = null
      this.$emit('close-action')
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
</style>
