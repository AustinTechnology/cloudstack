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
  <div>
    <h3>{{ $t('label.fileserver.unc') }}</h3>
    <p v-if="!host">{{ $t('message.fileserver.connect.nohost') }}</p>
    <div v-else>
      <a-typography-text :copyable="{ text: unc }" code style="font-size: 15px">{{ unc }}</a-typography-text>
      <p class="hint" style="margin-top: 6px">{{ $t('message.fileserver.connect.name') }}</p>
      <a-alert v-if="!joined" type="info" showIcon :message="$t('label.fileserver.connect.notjoined.note')" style="margin: 8px 0" />
      <a-card v-for="(step, i) in steps.filter(s => s.os)" :key="i" size="small" :title="step.os" style="margin-top: 8px">
        <a-typography-text :copyable="{ text: step.command }" code>{{ step.command }}</a-typography-text>
        <div class="hint">{{ $t(step.note) }}</div>
      </a-card>
      <p class="hint" style="margin-top: 12px">{{ $t('message.fileserver.connect.requirements') }}</p>
    </div>
  </div>
</template>

<script>
import { connectionSteps, serverHost, uncPath } from './fileServerModel'

export default {
  name: 'FileServerConnectInfo',
  props: {
    server: { type: Object, required: true },
    shareName: { type: String, default: '' }
  },
  computed: {
    host () { return serverHost(this.server) },
    unc () { return uncPath(this.server, this.shareName) },
    steps () { return connectionSteps(this.server, this.shareName) },
    joined () { return ['joined', 'degraded'].includes(this.server.directorystate) }
  }
}
</script>

<style scoped>
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
</style>
