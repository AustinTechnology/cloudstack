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
  <div>
    <a-alert v-if="resource.failurereason" type="error" show-icon :message="resource.failurereason" style="margin-bottom: 12px" />
    <div v-if="needsInput.length">
      <h4>{{ $t('label.halopsa.provisioning.needsinput') }}</h4>
      <a-table
size="small"
:columns="needsColumns"
:dataSource="needsInput"
:rowKey="(r, i) => r.field + i"
:pagination="false"
style="margin-bottom: 12px" />
    </div>
    <div v-if="plan">
      <div v-for="w in plan.warnings" :key="w">
        <a-alert type="warning" show-icon :message="w" style="margin-bottom: 4px" />
      </div>
      <h4>{{ $t('label.halopsa.provisioning.steps') }}</h4>
      <a-table
size="small"
:columns="stepColumns"
:dataSource="steps"
:rowKey="(r) => r.key"
:pagination="false"
style="margin-bottom: 12px">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'state'"><a-tag :color="color(record.state)">{{ record.state }}</a-tag></template>
        </template>
      </a-table>
      <div v-if="billingImpact.length">
        <h4>{{ $t('label.halopsa.provisioning.billing') }}</h4>
        <a-table size="small" :columns="billingColumns" :dataSource="billingImpact" :rowKey="(r) => r.itemId" :pagination="false" />
      </div>
    </div>
    <a-empty v-else-if="!needsInput.length" />
  </div>
</template>

<script>
function parse (s) {
  try {
    return s ? JSON.parse(s) : null
  } catch (e) {
    return null
  }
}

export default {
  name: 'OrderPlanTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      needsColumns: [
        { title: this.$t('label.name'), dataIndex: 'field', width: 200 },
        { title: this.$t('label.description'), dataIndex: 'reason' }
      ],
      stepColumns: [
        { title: '#', dataIndex: 'seq', width: 60 },
        { title: this.$t('label.action'), dataIndex: 'step', width: 150 },
        { title: this.$t('label.description'), dataIndex: 'summary' },
        { title: this.$t('label.state'), dataIndex: 'state', width: 120 },
        { title: this.$t('label.halopsa.provisioning.result'), dataIndex: 'result' },
        { title: this.$t('label.error'), dataIndex: 'error' }
      ],
      billingColumns: [
        { title: this.$t('label.halopsa.provisioning.item'), dataIndex: 'itemId', width: 100 },
        { title: this.$t('label.halopsa.provisioning.component'), dataIndex: 'component', width: 140 },
        { title: this.$t('label.halopsa.provisioning.ordered'), dataIndex: 'ordered', width: 100 },
        { title: this.$t('label.halopsa.provisioning.current'), dataIndex: 'currentBilled', width: 120 },
        { title: this.$t('label.halopsa.provisioning.after'), dataIndex: 'afterOrder', width: 120 }
      ]
    }
  },
  computed: {
    plan () {
      return parse(this.resource.plan)
    },
    needsInput () {
      return parse(this.resource.needsinput) || []
    },
    jobs () {
      return parse(this.resource.jobs) || []
    },
    billingImpact () {
      return this.plan && this.plan.billing && this.plan.billing.impact ? this.plan.billing.impact : []
    },
    steps () {
      // the plan's steps, with the live state of each once it has become a job
      const byKey = {}
      for (const j of this.jobs) {
        byKey[j.key] = j
      }
      return ((this.plan && this.plan.steps) || []).map(s => {
        const j = byKey[s.naturalKey] || {}
        return { key: s.naturalKey, seq: s.seq, step: s.step, summary: s.summary, state: j.state || '', result: j.result || '', error: j.error || '' }
      })
    }
  },
  methods: {
    color (state) {
      return { succeeded: 'green', failed: 'red', running: 'blue', skipped: 'orange', rolled_back: 'purple' }[state] || 'default'
    }
  }
}
</script>
