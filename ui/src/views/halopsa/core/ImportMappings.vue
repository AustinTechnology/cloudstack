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
      <a-alert type="info" show-icon :message="$t('message.halopsa.core.mapping.import')" style="margin-bottom: 12px" />
      <a-textarea v-model:value="rows" :rows="8" placeholder="[{&quot;scope&quot;: &quot;domain&quot;, &quot;domain_uuid&quot;: &quot;...&quot;, &quot;halo_client_id&quot;: 716, &quot;status&quot;: &quot;confirmed&quot;}]" />
      <div v-if="report" style="margin-top: 16px">
        <a-alert
:type="report.conflict > 0 ? 'warning' : 'success'"
show-icon
          :message="(report.dryrun ? $t('label.halopsa.core.dryrun') : $t('label.halopsa.core.applied')) + ': ' + summary"
style="margin-bottom: 8px" />
        <a-table size="small" :columns="columns" :dataSource="report.rows || []" :rowKey="r => r.index" :pagination="{ defaultPageSize: 10 }" />
      </div>
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.close') }}</a-button>
        <a-button :disabled="!rows" @click="run(true)">{{ $t('label.halopsa.core.dryrun') }}</a-button>
        <a-button type="primary" danger :disabled="!report || !report.dryrun || report.create === 0" @click="run(false)">{{ $t('label.halopsa.core.import.apply') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'

export default {
  name: 'ImportHaloMappings',
  props: {
    resource: {
      type: Object,
      default: () => ({})
    }
  },
  data () {
    return {
      loading: false,
      rows: '',
      report: null,
      columns: [
        { title: '#', dataIndex: 'index', width: 60 },
        { title: this.$t('label.halopsa.core.subject'), dataIndex: 'subject' },
        { title: this.$t('label.halopsa.core.outcome'), dataIndex: 'outcome', width: 160 },
        { title: this.$t('label.description'), dataIndex: 'detail' }
      ]
    }
  },
  computed: {
    summary () {
      const r = this.report
      return r ? ['create', 'skipidentical', 'conflict', 'skipnoclient', 'skipnotconfirmed'].map(k => k + ' ' + r[k]).join(', ') : ''
    }
  },
  methods: {
    run (dryrun) {
      this.loading = true
      postAPI('importHaloCustomerMappings', { rows: this.rows, dryrun: dryrun }).then(json => {
        this.report = json.importhalocustomermappingsresponse
        if (!dryrun) {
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
