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
  <div class="spla-windows-vm">
    <h4 style="margin-top: 16px">{{ $t('label.spla.windows.class') }}</h4>
    <a-alert v-if="error" type="info" show-icon :message="error" style="margin-bottom: 8px" />
    <a-spin :spinning="loading">
      <a-descriptions v-if="vm" size="small" bordered :column="1">
        <a-descriptions-item :label="$t('label.spla.windows.osclass')">
          <a-tag :color="classColor(vm.osclass)">{{ vm.osclass }}</a-tag>
          <span class="muted">{{ $t('label.spla.windows.source') }}: {{ vm.ossource }}</span>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('label.spla.windows.vcpu')">
          {{ vm.vcpu === undefined ? $t('label.spla.windows.unknown') : vm.vcpu }}
          <span class="muted">{{ vm.vcpusource }}</span>
        </a-descriptions-item>
        <a-descriptions-item v-if="vm.exemptreason" :label="$t('label.spla.exemption')">{{ vm.exemptreason }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.spla.windows.products')">{{ vm.products || $t('label.spla.none') }}</a-descriptions-item>
        <a-descriptions-item v-if="vm.exemptions" :label="$t('label.spla.exemption')">{{ vm.exemptions }}</a-descriptions-item>
        <a-descriptions-item v-if="vm.exceptions" :label="$t('label.spla.exceptions')">{{ vm.exceptions }}</a-descriptions-item>
        <a-descriptions-item v-if="vm.overridereason" :label="$t('label.spla.windows.override')">
          {{ vm.overridereason }} ({{ vm.overridefrom }}<span v-if="vm.overrideto"> – {{ vm.overrideto }}</span>)
        </a-descriptions-item>
        <a-descriptions-item :label="$t('label.spla.day')">{{ vm.day }}</a-descriptions-item>
      </a-descriptions>
      <span v-else-if="!loading && !error" class="muted">{{ $t('label.spla.windows.not.sampled') }}</span>
    </a-spin>
    <div v-if="vm && canWrite" style="margin-top: 8px">
      <a-button size="small" @click="open = true">{{ $t('label.spla.windows.override.set') }}</a-button>
    </div>
    <template v-if="canHistory && history.length">
      <h4 style="margin-top: 16px">{{ $t('label.spla.windows.history') }}</h4>
      <a-table
size="small"
row-key="id"
:pagination="false"
:columns="historyColumns"
:data-source="history" />
    </template>
    <override-form
v-if="open"
:vm="vm"
@close="open = false"
@saved="saved" />
  </div>
</template>

<script>
import { callAPI } from '@/api'
import { listOf, errText, dateTime } from '../util'
import OverrideForm from './OverrideForm.vue'

// The windows lane's part of the instance "Licences" tab: OS class and source, cores and source, counted products, exemptions, and for administrators the
// class override and its History. Rendered in the default slot of LicencesTab.vue.
export default {
  name: 'SplaWindowsVmPanel',
  components: { OverrideForm },
  props: {
    resource: { type: Object, required: true }
  },
  data () {
    return { vm: null, history: [], loading: false, error: '', open: false }
  },
  computed: {
    canWrite () {
      return 'updateSplaVmClass' in this.$store.getters.apis
    },
    canHistory () {
      return 'listSplaHistory' in this.$store.getters.apis
    },
    historyColumns () {
      return [
        { title: this.$t('label.spla.day'), dataIndex: 'created', customRender: ({ text }) => dateTime(text) },
        { title: this.$t('label.spla.action'), dataIndex: 'eventtype' },
        { title: this.$t('label.description'), dataIndex: 'description' },
        { title: this.$t('label.username'), dataIndex: 'username' }
      ]
    }
  },
  watch: {
    'resource.id' () {
      this.load()
    }
  },
  created () {
    this.load()
  },
  methods: {
    classColor (c) {
      return { windows_server: 'blue', windows_desktop: 'orange', unknown: 'red' }[c] || 'default'
    },
    load () {
      this.loading = true
      this.error = ''
      callAPI('listSplaVms', { id: this.resource.id }).then(json => {
        this.vm = listOf(json, 'listSplaVms', 'splavm')[0] || null
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
      if (this.canHistory) {
        callAPI('listSplaHistory', { resourcetype: 'vmclass', resourceid: this.resource.id }).then(json => {
          this.history = listOf(json, 'listSplaHistory', 'splahistory')
        }).catch(() => { this.history = [] })
      }
    },
    saved () {
      this.open = false
      this.load()
    }
  }
}
</script>

<style scoped>
.muted { color: #888; margin-left: 8px; }
</style>
