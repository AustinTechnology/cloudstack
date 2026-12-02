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
  <div class="spla-tab">
    <a-alert v-if="error" type="info" show-icon :message="error" style="margin-bottom: 12px" />
    <h4>{{ $t('label.spla.assignments') }}</h4>
    <a-table
size="small"
row-key="id"
:pagination="false"
:loading="loading"
:columns="assignmentColumns"
:data-source="assignments">
      <template #emptyText>{{ $t('label.spla.none') }}</template>
    </a-table>
    <template v-if="kind === 'domain'">
      <h4 style="margin-top: 16px">{{ $t('label.spla.usage') }}</h4>
      <a-table
size="small"
row-key="rk"
:pagination="false"
:loading="loading"
:columns="usageColumns"
:data-source="usage">
        <template #emptyText>{{ $t('label.spla.none') }}</template>
      </a-table>
    </template>
    <!-- lane slot: the windows lane shows the VM's OS class and cores here, the directory lane the domain's directory source -->
    <slot>
      <spla-windows-vm-panel v-if="kind === 'vm' && 'listSplaVms' in $store.getters.apis" :resource="resource" />
    </slot>
  </div>
</template>

<script>
import { callAPI } from '@/api'
import { listOf, errText, num, today, daysAgo } from './util'
import SplaWindowsVmPanel from './components/WindowsVmPanel.vue'

// The "Licences" tab of an instance (kind "vm") or a domain (kind "domain"). Core owns this file; lanes add their panels through the default slot.
export default {
  name: 'SplaLicencesTab',
  components: { SplaWindowsVmPanel },
  props: {
    resource: { type: Object, required: true },
    kind: { type: String, default: 'vm' }
  },
  data () {
    return { assignments: [], usage: [], loading: false, error: '' }
  },
  computed: {
    assignmentColumns () {
      return [
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.spla.reason'), dataIndex: 'reason' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'quantity' },
        { title: this.$t('label.spla.valid.from'), dataIndex: 'validfrom' },
        { title: this.$t('label.spla.valid.to'), dataIndex: 'validto' }
      ]
    },
    usageColumns () {
      return [
        { title: this.$t('label.spla.key'), dataIndex: 'productkey' },
        { title: this.$t('label.spla.day'), dataIndex: 'day' },
        { title: this.$t('label.spla.quantity'), dataIndex: 'quantity', customRender: ({ text }) => num(text) }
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
    load () {
      this.loading = true
      this.error = ''
      const q = this.kind === 'vm' ? { vmid: this.resource.id } : { domainid: this.resource.id }
      const calls = [callAPI('listSplaAssignments', { ...q, includeended: true }).then(j => { this.assignments = listOf(j, 'listSplaAssignments', 'splaassignment') })]
      if (this.kind === 'domain') {
        calls.push(callAPI('listSplaUsage', { domainid: this.resource.id, startdate: daysAgo(1), enddate: today() }).then(j => {
          const latest = {}
          listOf(j, 'listSplaUsage', 'splausage').forEach(r => { if (!latest[r.productkey] || latest[r.productkey].day < r.day) latest[r.productkey] = r })
          this.usage = Object.values(latest).map((r, i) => ({ ...r, rk: i }))
        }))
      }
      Promise.all(calls).catch(e => { this.error = errText(e) }).finally(() => { this.loading = false })
    }
  }
}
</script>
