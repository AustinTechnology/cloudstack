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
  <div class="spla-instances">
    <a-card :bordered="false" class="head">
      <a-breadcrumb>
        <a-breadcrumb-item><safety-certificate-outlined /> {{ $t('label.spla') }}</a-breadcrumb-item>
        <a-breadcrumb-item>{{ $t('label.spla.instances') }}</a-breadcrumb-item>
      </a-breadcrumb>
    </a-card>
    <a-card :bordered="false" style="margin-top: 12px">
      <div class="toolbar">
        <a-input v-model:value="f.keyword" allow-clear :placeholder="$t('label.spla.windows.vm.name')" style="width: 200px" @press-enter="load" />
        <a-select
v-model:value="f.osclass"
allow-clear
:placeholder="$t('label.spla.windows.osclass')"
style="width: 190px"
:options="classOptions"
@change="load" />
        <a-button @click="load"><reload-outlined /></a-button>
        <a-button v-if="admin" :type="f.osclass === 'unknown' ? 'primary' : 'default'" @click="toggleUnknown">{{ $t('label.spla.windows.unknown.only') }}</a-button>
        <span class="spacer" />
        <span class="muted" v-if="day">{{ $t('label.spla.day') }}: {{ day }}</span>
      </div>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 12px" />
      <a-table
size="small"
row-key="id"
:loading="loading"
:columns="columns"
:data-source="rows"
:pagination="{ pageSize: 25, showSizeChanger: false }"
:scroll="{ x: 'max-content' }">
        <template #bodyCell="{ column, record, text }">
          <template v-if="column.dataIndex === 'name'">
            {{ record.name }}
            <a-tooltip :title="record.id"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'osclass'">
            <a-tag :color="classColor(text)">{{ text }}</a-tag>
            <a-tag v-if="record.overridereason" color="purple">{{ $t('label.spla.windows.override') }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'vcpu'">
            <span v-if="record.vcpu === undefined" style="color: #cf1322">{{ $t('label.spla.windows.unknown') }}</span>
            <span v-else>{{ record.vcpu }}</span>
            <a-tooltip :title="record.vcpusource"><info-circle-outlined style="margin-left: 4px; color: #999" /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'exceptions'">
            <a-tag v-for="c in (text ? text.split(', ') : [])" :key="c" color="red">{{ c }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a v-if="canWrite" @click="edit = record">{{ $t('label.spla.windows.override.set') }}</a>
          </template>
        </template>
      </a-table>
    </a-card>
    <override-form
v-if="edit"
:vm="edit"
@close="edit = null"
@saved="saved" />
  </div>
</template>

<script>
import { callAPI } from '@/api'
import { listOf, errText } from './util'
import OverrideForm from './components/OverrideForm.vue'

// Every VM of the latest sampled day with its licensing OS class (and the rule that decided it), core count and source, counted products, exemptions and
// exceptions (listSplaVms). Administrators can override the class; a customer sees only their own VMs, when the customer view is on.
export default {
  name: 'SplaInstances',
  components: { OverrideForm },
  data () {
    return {
      rows: [],
      day: '',
      loading: false,
      error: '',
      edit: null,
      f: { keyword: '', osclass: undefined },
      classOptions: ['windows_server', 'windows_desktop', 'linux', 'other', 'unknown'].map(value => ({ value }))
    }
  },
  computed: {
    admin () {
      return this.$store.getters.userInfo.roletype === 'Admin'
    },
    canWrite () {
      return 'updateSplaVmClass' in this.$store.getters.apis
    },
    columns () {
      return [
        { title: this.$t('label.name'), dataIndex: 'name', sorter: (a, b) => (a.name || '').localeCompare(b.name || '') },
        ...(this.admin ? [{ title: this.$t('label.domain'), dataIndex: 'domain' }] : []),
        { title: this.$t('label.spla.windows.osclass'), dataIndex: 'osclass' },
        { title: this.$t('label.spla.windows.source'), dataIndex: 'ossource' },
        { title: this.$t('label.spla.windows.vcpu'), dataIndex: 'vcpu' },
        { title: this.$t('label.state'), dataIndex: 'state' },
        { title: this.$t('label.spla.windows.products'), dataIndex: 'products' },
        { title: this.$t('label.spla.exemption'), dataIndex: 'exemptions' },
        { title: this.$t('label.spla.exceptions'), dataIndex: 'exceptions' },
        ...(this.canWrite ? [{ title: '', dataIndex: 'actions' }] : [])
      ]
    }
  },
  created () {
    this.load()
  },
  methods: {
    classColor (c) {
      return { windows_server: 'blue', windows_desktop: 'orange', unknown: 'red' }[c] || 'default'
    },
    toggleUnknown () {
      this.f.osclass = this.f.osclass === 'unknown' ? undefined : 'unknown'
      this.load()
    },
    load () {
      this.loading = true
      this.error = ''
      const p = {}
      if (this.f.keyword) p.keyword = this.f.keyword
      if (this.f.osclass) p.osclass = this.f.osclass
      callAPI('listSplaVms', p).then(json => {
        this.rows = listOf(json, 'listSplaVms', 'splavm')
        this.day = this.rows.length ? this.rows[0].day : ''
      }).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    },
    saved () {
      this.edit = null
      this.load()
    }
  }
}
</script>

<style scoped>
.head :deep(.ant-card-body) { padding: 12px 24px; }
.toolbar { display: flex; gap: 8px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.spacer { flex: 1; }
.muted { color: #888; }
</style>
