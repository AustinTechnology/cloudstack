<!--
Licensed to the Apache Software Foundation (ASF) under one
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
  <div>
    <div style="margin-bottom: 12px">
      <a-button type="link" @click="fetch"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="events"
      :rowKey="(e) => e.id"
      :pagination="{ defaultPageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'created'">{{ $toLocaleDate(record.created) }}</template>
        <template v-if="column.dataIndex === 'eventtype'"><a-tag>{{ record.eventtype }}</a-tag></template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI } from '@/api'

// The History tab of every Recovery Labs object (DESIGN 12.2): time, type, description, user. The resource type follows the page that shows it.
const TYPES = { recoverylabjob: 'job', recoverylabrun: 'run', recoverylabsource: 'source', recoverylab: 'lab' }

export default {
  name: 'RecoveryLabsHistoryTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      events: [],
      busy: false,
      timer: null,
      columns: [
        { title: this.$t('label.date'), dataIndex: 'created', width: 190 },
        { title: this.$t('label.type'), dataIndex: 'eventtype', width: 190 },
        { title: this.$t('label.description'), dataIndex: 'description' },
        { title: this.$t('label.username'), dataIndex: 'username', width: 180 }
      ]
    }
  },
  watch: {
    'resource.id' () {
      this.fetch()
    }
  },
  created () {
    this.fetch()
    // A run that is still in progress keeps writing History
    this.timer = setInterval(() => {
      if (this.resource.status === 'In Progress') {
        this.fetch(true)
      }
    }, 15000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    fetch (quiet) {
      const type = TYPES[this.$route.meta.name]
      if (!type) {
        return
      }
      this.busy = quiet !== true
      getAPI('listRecoveryLabHistory', { resourcetype: type, resourceid: this.resource.id }).then(json => {
        this.events = json.listrecoverylabhistoryresponse.recoverylabhistory || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    }
  }
}
</script>
