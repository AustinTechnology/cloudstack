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
:loading="loading"
:columns="columns"
:dataSource="events"
:pagination="{ pageSize: 25 }"
rowKey="id">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'created'">{{ $toLocaleDate(record.created) }}</template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { listHistory } from './fileServerApi'

export default {
  name: 'FileServerHistoryTab',
  props: {
    server: { type: Object, required: true },
    refreshKey: { type: Number, default: 0 }
  },
  data () {
    return { loading: false, events: [] }
  },
  computed: {
    columns () {
      return [
        { key: 'created', title: this.$t('label.time') },
        { key: 'eventtype', dataIndex: 'eventtype', title: this.$t('label.type') },
        { key: 'description', dataIndex: 'description', title: this.$t('label.description') },
        { key: 'username', dataIndex: 'username', title: this.$t('label.user') }
      ]
    }
  },
  watch: {
    refreshKey () { this.load() }
  },
  created () {
    this.load()
  },
  methods: {
    load () {
      this.loading = true
      listHistory(this.server.id).then(l => { this.events = l }).catch(e => this.$notifyError(e)).finally(() => { this.loading = false })
    }
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 12px; }
</style>
