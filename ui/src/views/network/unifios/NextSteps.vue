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
  <div class="next-steps">
    <a-alert v-if="!controller.informurl" type="info" showIcon :message="$t('message.unifios.nextsteps.pending')" />
    <template v-else>
      <h4>{{ $t('label.unifios.firstlogin') }}</h4>
      <p v-if="existingLogin">{{ $t('message.unifios.firstlogin.existing') }}</p>
      <p v-else-if="ownerusername">{{ $t('message.unifios.firstlogin.owner', { owner: ownerusername }) }}</p>
      <p v-else>{{ $t('message.unifios.firstlogin.generic') }}</p>
      <a v-if="controller.weburl" :href="controller.weburl" target="_blank" rel="noopener noreferrer">{{ controller.weburl }}</a>

      <h4>{{ $t('label.unifios.informurl') }}</h4>
      <a-typography-text :copyable="{ text: controller.informurl }" code>{{ controller.informurl }}</a-typography-text>

      <h4>{{ $t('label.unifios.newdevices') }}</h4>
      <p class="hint">{{ $t('message.unifios.newdevices') }}</p>
      <a-typography-text :copyable="{ text: command }" code>{{ command }}</a-typography-text>

      <h4>{{ $t('label.unifios.existingdevices') }}</h4>
      <p class="hint">{{ $t('message.unifios.existingdevices') }}</p>
      <p><strong>{{ $t('label.unifios.override.path') }}</strong></p>
      <a-typography-text :copyable="{ text: controller.hostname }" code>{{ controller.hostname }}</a-typography-text>

      <a-alert type="warning" showIcon :message="$t('message.unifios.certificate')" style="margin-top: 16px" />
    </template>
  </div>
</template>

<script>
import { setInformCommand } from './unifiosModel'

// The "next steps" block of DESIGN 6.4 and 7.3: shown on the wizard's last page and on the Overview tab. The inform URL, the console
// host name and the login link all come from the controller response, so nothing here knows the platform's base domain.
export default {
  name: 'UniFiOSNextSteps',
  props: {
    controller: { type: Object, required: true },
    ownerusername: { type: String, default: '' }
  },
  computed: {
    command () { return setInformCommand(this.controller) },
    existingLogin () { return this.controller.setupmode === 'restore_unifi' }
  }
}
</script>

<style scoped>
h4 { margin: 14px 0 4px; }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; margin-bottom: 4px; }
</style>
