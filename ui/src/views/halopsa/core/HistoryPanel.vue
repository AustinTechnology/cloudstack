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
    <div style="display: flex; gap: 12px; margin-bottom: 12px">
      <a-select v-model:value="feature" style="min-width: 160px" allow-clear :placeholder="$t('label.halopsa.core.feature')">
        <a-select-option v-for="f in features" :key="f" :value="f">{{ f }}</a-select-option>
      </a-select>
      <a-button type="link" @click="fetch"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="filtered"
      :rowKey="(e, i) => e.timestamp + '-' + i"
      :pagination="{ defaultPageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'timestamp'">{{ $toLocaleDate(record.timestamp) }}</template>
        <template v-if="column.dataIndex === 'type'"><a-tag>{{ record.type }}</a-tag></template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'HaloHistoryPanel',
  props: {
    resourceType: {
      type: String,
      required: true
    },
    resourceId: {
      type: String,
      required: true
    }
  },
  data () {
    return {
      events: [],
      feature: undefined,
      busy: false,
      columns: [
        { title: this.$t('label.date'), dataIndex: 'timestamp', width: 190 },
        { title: this.$t('label.halopsa.core.feature'), dataIndex: 'feature', width: 120 },
        { title: this.$t('label.type'), dataIndex: 'type', width: 170 },
        { title: this.$t('label.description'), dataIndex: 'description' },
        { title: this.$t('label.username'), dataIndex: 'username', width: 180 }
      ]
    }
  },
  computed: {
    features () {
      return [...new Set(this.events.map(e => e.feature))].sort()
    },
    filtered () {
      return this.feature ? this.events.filter(e => e.feature === this.feature) : this.events
    }
  },
  watch: {
    resourceId () {
      this.fetch()
    }
  },
  created () {
    this.fetch()
  },
  methods: {
    fetch () {
      this.busy = true
      getAPI('listHaloHistory', { resourcetype: this.resourceType, resourceid: this.resourceId }).then(json => {
        this.events = json.listhalohistoryresponse.halohistory || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    }
  }
}
</script>
