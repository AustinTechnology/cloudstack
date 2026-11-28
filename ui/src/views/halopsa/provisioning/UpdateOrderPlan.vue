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
      <a-alert type="info" show-icon :message="$t('message.halopsa.provisioning.plan.update')" style="margin-bottom: 12px" />
      <div v-for="n in needsInput" :key="n.field + n.reason">
        <a-alert type="warning" show-icon :message="n.field" :description="n.reason" style="margin-bottom: 4px" />
      </div>
      <a-textarea v-model:value="overrides" :rows="8" style="margin-top: 12px; font-family: monospace" />
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.close') }}</a-button>
        <a-button type="primary" :disabled="!overrides" :loading="loading" @click="submit">{{ $t('label.halopsa.provisioning.plan.update') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'

export default {
  name: 'UpdateHaloOrderPlan',
  props: {
    resource: {
      type: Object,
      default: () => ({})
    }
  },
  data () {
    return { loading: false, overrides: '' }
  },
  computed: {
    needsInput () {
      try {
        return this.resource.needsinput ? JSON.parse(this.resource.needsinput) : []
      } catch (e) {
        return []
      }
    }
  },
  methods: {
    submit () {
      this.loading = true
      postAPI('updateHaloOrderPlan', { id: this.resource.id, expectedrevision: this.resource.planrevision, overrides: this.overrides }).then(() => {
        this.$emit('refresh-data')
        this.closeAction()
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    closeAction () {
      this.$emit('close-action')
    }
  }
}
</script>
