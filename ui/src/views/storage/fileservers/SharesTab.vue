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
      <a-button v-if="canManage" type="primary" :disabled="!ready" @click="editing = { share: null }">
        <template #icon><plus-outlined /></template>{{ $t('label.fileserver.share.create') }}
      </a-button>
      <a-button @click="load"><template #icon><reload-outlined /></template>{{ $t('label.refresh') }}</a-button>
      <span v-if="!ready" class="hint">{{ $t('message.fileserver.share.server.notready') }}</span>
    </div>
    <a-table
      size="small"
      :loading="loading"
      :columns="columns"
      :dataSource="shares"
      :pagination="false"
      rowKey="id">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'name'">
          <strong>{{ record.name }}</strong>
          <div class="hint" v-if="record.description">{{ record.description }}</div>
        </template>
        <template v-else-if="column.key === 'uncpath'">
          <a-typography-text :copyable="{ text: record.uncpath }" code>{{ record.uncpath }}</a-typography-text>
        </template>
        <template v-else-if="column.key === 'usage'">
          {{ usage(record) }}
        </template>
        <template v-else-if="column.key === 'state'">
          <a-tooltip :title="record.error">
            <a-badge :status="badge(record.state)" :text="record.state" />
          </a-tooltip>
        </template>
        <template v-else-if="column.key === 'actions'">
          <span v-if="canManage && ['ready', 'failed'].includes(record.state)">
            <a-button v-if="record.state === 'ready'" size="small" @click="editing = { share: record }">
              <template #icon><edit-outlined /></template>
            </a-button>
            <a-button size="small" danger style="margin-left: 4px" @click="confirmDelete(record)">
              <template #icon><delete-outlined /></template>
            </a-button>
          </span>
        </template>
      </template>
    </a-table>
    <share-form
      v-if="editing"
      :server="server"
      :share="editing.share"
      @close="editing = null"
      @done="load" />
  </div>
</template>

<script>
import { Modal } from 'ant-design-vue'
import { postAPI } from '@/api'
import { listShares } from './fileServerApi'
import { formatBytes } from './fileServerModel'
import ShareForm from './ShareForm.vue'

export default {
  name: 'FileServerSharesTab',
  components: { ShareForm },
  props: {
    server: { type: Object, required: true },
    refreshKey: { type: Number, default: 0 }
  },
  emits: ['changed'],
  data () {
    return { loading: false, shares: [], editing: null }
  },
  computed: {
    canManage () {
      return 'createFileShare' in this.$store.getters.apis
    },
    ready () {
      return this.server.state === 'Ready'
    },
    columns () {
      return [
        { key: 'name', title: this.$t('label.name') },
        { key: 'uncpath', title: this.$t('label.fileserver.unc') },
        { key: 'usage', title: this.$t('label.fileserver.share.usage') },
        { key: 'state', title: this.$t('label.state') },
        { key: 'actions', title: '', align: 'right' }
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
      listShares(this.server.id).then(list => { this.shares = list }).catch(e => this.$notifyError(e)).finally(() => { this.loading = false })
    },
    usage (s) {
      const used = formatBytes(s.usedbytes)
      if (s.quotabytes) return (used || '?') + ' / ' + formatBytes(s.quotabytes)
      return used ? used + ' (' + this.$t('label.fileserver.share.noquota') + ')' : ''
    },
    badge (state) {
      return { ready: 'success', creating: 'processing', deleting: 'processing', failed: 'error' }[state] || 'default'
    },
    confirmDelete (share) {
      const used = formatBytes(share.usedbytes)
      Modal.confirm({
        title: this.$t('label.fileserver.share.delete'),
        content: this.$t('message.fileserver.share.delete', { name: share.name, used: used || this.$t('label.unknown') }),
        okType: 'danger',
        okText: this.$t('label.delete'),
        cancelText: this.$t('label.cancel'),
        onOk: () => postAPI('deleteFileShare', { id: share.id }).then(json => {
          this.$pollJob({
            jobId: json.deletefileshareresponse.jobid,
            title: this.$t('label.fileserver.share.delete'),
            description: share.name,
            successMethod: () => this.load(),
            errorMethod: () => this.load()
          })
        }).catch(e => this.$notifyError(e))
      })
    }
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 12px; display: flex; gap: 8px; align-items: center; }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
</style>
