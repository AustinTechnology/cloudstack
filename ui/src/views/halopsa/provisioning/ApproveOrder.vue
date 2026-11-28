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
      <a-alert type="warning" show-icon :message="$t('message.halopsa.provisioning.approve')" style="margin-bottom: 12px" />
      <a-alert
        v-if="resource.executionmode !== 'live'"
        type="info"
        show-icon
        :message="$t('message.halopsa.provisioning.approve.notlive', { mode: resource.executionmode })"
        style="margin-bottom: 12px" />
      <div v-for="p in problems" :key="p">
        <a-alert type="error" show-icon :message="p" style="margin-bottom: 4px" />
      </div>
      <div v-for="w in warnings" :key="w">
        <a-alert type="warning" show-icon :message="w" style="margin-bottom: 4px" />
      </div>
      <a-table
size="small"
:columns="columns"
:dataSource="steps"
:rowKey="(r) => r.naturalKey"
:pagination="false"
style="margin-top: 8px" />
      <a-table
v-if="impact.length"
size="small"
:columns="impactColumns"
:dataSource="impact"
:rowKey="(r) => r.itemId"
:pagination="false"
style="margin-top: 8px" />
      <a-alert v-if="result" :type="result.started ? 'success' : 'info'" show-icon :message="result.message" style="margin-top: 12px" />
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.close') }}</a-button>
        <a-button :loading="loading" @click="run(true)">{{ $t('label.halopsa.core.dryrun') }}</a-button>
        <a-button type="primary" danger :disabled="problems.length > 0 || (result && result.started)" :loading="loading" @click="run(false)">{{ $t('label.halopsa.provisioning.approve') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'

export default {
  name: 'ApproveHaloOrder',
  props: {
    resource: {
      type: Object,
      default: () => ({})
    }
  },
  data () {
    return {
      loading: false,
      result: null,
      columns: [
        { title: '#', dataIndex: 'seq', width: 60 },
        { title: this.$t('label.action'), dataIndex: 'step', width: 150 },
        { title: this.$t('label.description'), dataIndex: 'summary' }
      ],
      impactColumns: [
        { title: this.$t('label.halopsa.provisioning.item'), dataIndex: 'itemId' },
        { title: this.$t('label.halopsa.provisioning.component'), dataIndex: 'component' },
        { title: this.$t('label.halopsa.provisioning.ordered'), dataIndex: 'ordered' },
        { title: this.$t('label.halopsa.provisioning.current'), dataIndex: 'currentBilled' },
        { title: this.$t('label.halopsa.provisioning.after'), dataIndex: 'afterOrder' }
      ]
    }
  },
  computed: {
    plan () {
      try {
        return this.resource.plan ? JSON.parse(this.resource.plan) : null
      } catch (e) {
        return null
      }
    },
    steps () {
      return this.plan ? this.plan.steps : []
    },
    problems () {
      return this.plan ? this.plan.problems : []
    },
    warnings () {
      return this.plan ? this.plan.warnings : []
    },
    impact () {
      return this.plan && this.plan.billing && this.plan.billing.impact ? this.plan.billing.impact : []
    }
  },
  methods: {
    run (validateOnly) {
      this.loading = true
      postAPI('approveHaloOrder', { id: this.resource.id, expectedrevision: this.resource.planrevision, validateonly: validateOnly }).then(json => {
        const r = json.approvehaloorderresponse
        this.result = { started: !validateOnly && r.approved, message: r.message }
        if (!validateOnly) {
          this.$emit('refresh-data')
        }
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    closeAction () {
      this.$emit('close-action')
    }
  }
}
</script>
