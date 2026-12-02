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
under the License. -->

<template>
  <div>
    <div class="toolbar">
      <a-button @click="load"><template #icon><reload-outlined /></template>{{ $t('label.refresh') }}</a-button>
    </div>
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="events"
      :pagination="{ pageSize: 25 }"
      rowKey="id">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'created'">{{ $toLocaleDate(record.created) }}</template>
        <template v-if="column.key === 'type'"><a-tag>{{ record.type }}</a-tag></template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { listEvents } from './unifiosApi'

// History tab (DESIGN 7.4): listUniFiOSControllerEvents, newest first. Times go through $toLocaleDate, which shows the browser's
// timezone (AWST for the operators). It re-lists every 15 s while the controller is Creating or Updating.
export default {
  name: 'UniFiOSHistoryTab',
  props: {
    resource: { type: Object, required: true },
    loading: { type: Boolean, default: false }
  },
  data () {
    return { busy: false, events: [], timer: null }
  },
  computed: {
    columns () {
      return [
        { key: 'created', title: this.$t('label.time'), width: 200 },
        { key: 'type', dataIndex: 'type', title: this.$t('label.type'), width: 180 },
        { key: 'description', dataIndex: 'description', title: this.$t('label.description') },
        { key: 'username', dataIndex: 'username', title: this.$t('label.user'), width: 160 }
      ]
    },
    watching () {
      return ['Creating', 'Updating'].includes(this.resource.status)
    }
  },
  watch: {
    'resource.id' () { this.load() },
    watching () { this.schedule() }
  },
  created () {
    this.load()
    this.schedule()
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    schedule () {
      clearInterval(this.timer)
      if (this.watching) this.timer = setInterval(this.load, 15000)
    },
    load () {
      this.busy = true
      listEvents(this.resource.id).then(l => { this.events = l }).catch(e => this.$notifyError(e)).finally(() => { this.busy = false })
    }
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 12px; }
</style>
