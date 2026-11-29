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
  <div class="form-layout">
    <a-spin :spinning="loading">
      <p>{{ $t('message.wireguard.config.no.private.key') }}</p>
      <p v-if="!loading && configs.length === 0">{{ $t('message.wireguard.no.running.vpn') }}</p>
      <p v-for="item in configs" :key="item.vpn.id">
        <a-button type="primary" @click="download(item)">
          <template #icon><download-outlined /></template>
          {{ $t('label.download.wireguard.config') }} ({{ item.vpn.publicip }})
        </a-button>
      </p>
      <div class="action-button">
        <a-button @click="$emit('close-action')">{{ $t('label.close') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { configFileName, downloadText, fetchWireGuardConfigs } from '@/utils/wireguard'

export default {
  name: 'DownloadVpnUserConfig',
  props: {
    resource: { type: Object, required: true }
  },
  data () {
    return { loading: true, configs: [] }
  },
  created () {
    fetchWireGuardConfigs(this.resource).then(configs => { this.configs = configs }).catch(error => {
      this.$notifyError(error)
    }).finally(() => { this.loading = false })
  },
  methods: {
    download (item) {
      downloadText(item.config, configFileName(this.resource, item.vpn))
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
