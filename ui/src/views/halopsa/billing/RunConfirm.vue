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
      <a-alert type="warning" show-icon :message="$t(titleKey)" :description="$t(messageKey)" style="margin-bottom: 16px" />
      <a-descriptions v-if="totals" size="small" bordered :column="1" style="margin-bottom: 16px">
        <a-descriptions-item :label="$t('label.halopsa.billing.period')">{{ resource.period }} ({{ totals.servicePeriod }})</a-descriptions-item>
        <a-descriptions-item :label="$t('label.halopsa.billing.changed')">{{ totals.changedLines }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.halopsa.billing.value.change')">{{ totals.estimatedValueChangeExTax }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.halopsa.billing.unmapped')">{{ unmappedResources }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.halopsa.billing.incomplete')">{{ incompleteResources }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.halopsa.billing.mode')">{{ resource.mode }}</a-descriptions-item>
      </a-descriptions>
      <a-alert v-if="error" type="error" show-icon :message="error" style="margin-bottom: 16px" />
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.cancel') }}</a-button>
        <a-button type="primary" danger :loading="loading" @click="confirm">{{ $t(titleKey) }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'

export default {
  name: 'BillingRunConfirm',
  props: {
    resource: {
      type: Object,
      required: true
    },
    currentAction: {
      type: Object,
      default: () => ({})
    }
  },
  data () {
    return { loading: false, error: '' }
  },
  computed: {
    approving () {
      return this.currentAction.api === 'approveHaloBillingRun'
    },
    titleKey () {
      return this.approving ? 'label.halopsa.billing.run.approve' : 'label.halopsa.billing.run.apply'
    },
    messageKey () {
      return this.approving ? 'message.halopsa.billing.run.approve' : 'message.halopsa.billing.run.apply'
    },
    totals () {
      try {
        return this.resource.totals ? JSON.parse(this.resource.totals) : null
      } catch (e) {
        return null
      }
    },
    incompleteResources () {
      return ((this.totals && this.totals.incompleteUsage) || []).reduce((n, u) => n + u.resources, 0)
    },
    unmappedResources () {
      return ((this.totals && this.totals.unmapped) || []).reduce((n, u) => n + u.resources, 0)
    }
  },
  methods: {
    confirm () {
      this.loading = true
      this.error = ''
      postAPI(this.currentAction.api, { id: this.resource.id }).then(() => {
        this.$emit('refresh-data')
        this.closeAction()
      }).catch(error => {
        this.error = (error.response && error.response.headers && error.response.headers['x-description']) || error.message
      }).finally(() => { this.loading = false })
    },
    closeAction () {
      this.$emit('close-action')
    }
  }
}
</script>
