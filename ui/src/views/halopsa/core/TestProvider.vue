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
      <a-alert
v-if="result"
:type="result.success ? 'success' : 'error'"
show-icon
:message="result.message"
        :description="result.agentname ? $t('label.halopsa.core.agent') + ': ' + result.agentname : ''"
style="margin-bottom: 16px" />
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.close') }}</a-button>
        <a-button type="primary" :loading="loading" @click="test">{{ $t('label.halopsa.core.provider.test') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'TestHaloProvider',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return { loading: false, result: null }
  },
  created () {
    this.test()
  },
  methods: {
    test () {
      this.loading = true
      getAPI('testHaloProvider', { id: this.resource.id }).then(json => {
        this.result = json.testhaloproviderresponse
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    closeAction () {
      this.$emit('close-action')
    }
  }
}
</script>
