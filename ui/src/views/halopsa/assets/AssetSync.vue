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
      <a-alert type="info" show-icon :message="$t('message.halopsa.assets.sync')" style="margin-bottom: 12px" />
      <div v-if="plan">
        <a-alert
          :type="blocked > 0 ? 'warning' : 'success'"
          show-icon
          :message="(applied ? $t('label.halopsa.assets.applied') : $t('label.halopsa.core.dryrun')) + ': ' + summary"
          style="margin-bottom: 8px" />
        <a-checkbox v-model:checked="showAll" style="margin-bottom: 8px">{{ $t('label.halopsa.assets.showall') }}</a-checkbox>
        <a-table size="small" :columns="columns" :dataSource="rows" :rowKey="(r, i) => r.resourceid + '-' + r.action + '-' + i" :pagination="{ defaultPageSize: 10 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'action'"><a-tag :color="color(record.action)">{{ record.action }}</a-tag></template>
            <template v-if="column.dataIndex === 'reason'">{{ record.blocked ? record.blocked + ' - ' : '' }}{{ record.outcome || record.reason }}</template>
          </template>
        </a-table>
      </div>
      <div class="action-button">
        <a-button @click="closeAction">{{ $t('label.close') }}</a-button>
        <a-button @click="run(true)">{{ $t('label.halopsa.core.dryrun') }}</a-button>
        <a-button type="primary" danger :disabled="!plan || applied || writes === 0 || blocked > 0" @click="run(false)">{{ $t('label.halopsa.assets.apply') }}</a-button>
      </div>
    </a-spin>
  </div>
</template>

<script>
import { postAPI } from '@/api'

const WRITES = ['create', 'update', 'inactivate']

export default {
  name: 'HaloAssetSync',
  props: {
    resource: {
      type: Object,
      default: () => ({})
    }
  },
  data () {
    return {
      loading: false,
      plan: null,
      applied: false,
      showAll: false,
      columns: [
        { title: this.$t('label.action'), dataIndex: 'action', width: 130 },
        { title: this.$t('label.name'), dataIndex: 'resourcename' },
        { title: this.$t('label.halopsa.assets.haloclient'), dataIndex: 'haloclientid', width: 110 },
        { title: this.$t('label.halopsa.assets.haloasset'), dataIndex: 'haloassetid', width: 110 },
        { title: this.$t('label.description'), dataIndex: 'reason' }
      ]
    }
  },
  computed: {
    rows () {
      const all = this.plan || []
      return this.showAll ? all : all.filter(r => r.action !== 'skip_internal' && r.action !== 'skip_unmapped' && r.action !== 'no_change')
    },
    writes () {
      return (this.plan || []).filter(r => WRITES.includes(r.action)).length
    },
    blocked () {
      return (this.plan || []).filter(r => r.blocked).length
    },
    summary () {
      const counts = {}
      for (const r of (this.plan || [])) {
        counts[r.action] = (counts[r.action] || 0) + 1
      }
      return Object.keys(counts).sort().map(k => k + ' ' + counts[k]).join(', ')
    }
  },
  methods: {
    run (dryrun) {
      this.loading = true
      postAPI('syncHaloAssets', { dryrun: dryrun }).then(json => {
        this.plan = json.synchaloassetsresponse.haloassetplan || []
        this.applied = !dryrun
        if (!dryrun) {
          this.$emit('refresh-data')
        }
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    color (action) {
      if (WRITES.includes(action)) {
        return action === 'inactivate' ? 'orange' : 'blue'
      }
      return { conflict: 'red', orphaned: 'red', deferred: 'gold' }[action] || 'default'
    },
    closeAction () {
      this.$emit('close-action')
    }
  }
}
</script>
