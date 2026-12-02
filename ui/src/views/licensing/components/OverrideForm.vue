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
  <a-modal
:visible="true"
:title="$t('label.spla.windows.override.set') + ' – ' + (vm && vm.name)"
width="560px"
:confirm-loading="saving"
:ok-text="$t('label.save')"
@ok="save"
@cancel="$emit('close')">
    <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
    <a-alert
v-if="vm && vm.overridereason"
type="info"
show-icon
:message="$t('label.spla.windows.override') + ': ' + vm.overridereason"
style="margin-bottom: 12px" />
    <a-form layout="vertical">
      <a-form-item :label="$t('label.spla.windows.osclass')">
        <a-select v-model:value="form.osclass" :options="classOptions" />
      </a-form-item>
      <a-form-item :label="$t('label.spla.reason')">
        <a-textarea v-model:value="form.reason" :rows="2" />
      </a-form-item>
      <a-row :gutter="12">
        <a-col :span="12"><a-form-item :label="$t('label.spla.valid.from')" :extra="$t('label.spla.valid.from.text')"><a-input v-model:value="form.validfrom" type="date" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item :label="$t('label.spla.valid.to')"><a-input v-model:value="form.validto" type="date" /></a-form-item></a-col>
      </a-row>
      <a-alert type="warning" show-icon :message="$t('label.spla.windows.override.text')" />
    </a-form>
    <template #footer>
      <a-button v-if="vm && vm.overridereason" danger :loading="saving" @click="clear">{{ $t('label.spla.windows.override.clear') }}</a-button>
      <a-button @click="$emit('close')">{{ $t('label.cancel') }}</a-button>
      <a-button type="primary" :loading="saving" @click="save">{{ $t('label.save') }}</a-button>
    </template>
  </a-modal>
</template>

<script>
import { postAPI } from '@/api'
import { errText } from '../util'

// Sets or clears the dated OS class override of one VM (updateSplaVmClass). Used by the Instances page and the instance Licences tab.
export default {
  name: 'SplaOverrideForm',
  props: {
    vm: { type: Object, default: null }
  },
  emits: ['close', 'saved'],
  data () {
    return {
      saving: false,
      error: '',
      form: { osclass: 'windows_server', reason: '', validfrom: '', validto: '' },
      classOptions: ['windows_server', 'windows_desktop', 'linux', 'other'].map(value => ({ value }))
    }
  },
  methods: {
    done (r) {
      this.$message.success(this.$t('label.spla.windows.override.done', { n: r.reevaluateddays || 0 }) + (r.skippeddays ? ' ' + this.$t('label.spla.windows.override.skipped', { n: r.skippeddays }) : ''))
      this.$emit('saved')
    },
    run (params) {
      this.saving = true
      this.error = ''
      postAPI('updateSplaVmClass', { vmid: this.vm.id, ...params }).then(json => {
        this.done((json && json.updatesplavmclassresponse && json.updatesplavmclassresponse.splavmclass) || {})
      }).catch(e => { this.error = errText(e) }).finally(() => { this.saving = false })
    },
    save () {
      const p = { osclass: this.form.osclass, reason: this.form.reason }
      if (this.form.validfrom) p.validfrom = this.form.validfrom
      if (this.form.validto) p.validto = this.form.validto
      this.run(p)
    },
    clear () {
      const p = { clear: true }
      if (this.form.validfrom) p.validfrom = this.form.validfrom
      this.run(p)
    }
  }
}
</script>
