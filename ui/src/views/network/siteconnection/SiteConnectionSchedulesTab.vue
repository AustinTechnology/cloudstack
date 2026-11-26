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
    <a-form layout="inline" style="margin-bottom: 16px" v-if="'createSiteConnectionSchedule' in $store.getters.apis">
      <a-form-item :label="$t('label.action')">
        <a-select v-model:value="form.action" style="min-width: 200px" :loading="loadingActions">
          <a-select-option v-for="a in schedulableActions" :key="a.id" :value="a.id">
            {{ a.name }}<span v-if="a.disruptive"> ({{ $t('label.siteconnection.disruptive') }})</span>
          </a-select-option>
        </a-select>
      </a-form-item>
      <a-form-item :label="$t('label.siteconnection.every.hours')">
        <a-input-number v-model:value="form.intervalhours" :min="1" :max="720" />
      </a-form-item>
      <a-form-item>
        <a-button type="primary" :disabled="!form.action" :loading="saving" @click="create">
          <plus-outlined /> {{ $t('label.siteconnection.add.schedule') }}
        </a-button>
      </a-form-item>
    </a-form>

    <a-table
      size="small"
      :columns="columns"
      :dataSource="schedules"
      :rowKey="s => s.id"
      :pagination="false">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'action'">{{ actionName(record.action) }}</template>
        <template v-if="column.dataIndex === 'intervalhours'">{{ record.intervalhours }} h</template>
        <template v-if="column.dataIndex === 'nextrun' || column.dataIndex === 'lastrun'">{{ record[column.dataIndex] ? $toLocaleDate(record[column.dataIndex]) : '' }}</template>
        <template v-if="column.dataIndex === 'enabled'">
          <a-switch size="small" :checked="record.enabled" @change="v => update(record, { enabled: v })" />
        </template>
        <template v-if="column.key === 'actions'">
          <a-popconfirm
            :title="$t('message.siteconnection.delete.schedule')"
            :okText="$t('label.yes')"
            :cancelText="$t('label.no')"
            @confirm="remove(record)">
            <a-button size="small" danger><delete-outlined /></a-button>
          </a-popconfirm>
        </template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { isAdmin } from '@/role'

export default {
  name: 'SiteConnectionSchedulesTab',
  props: {
    resource: {
      type: Object,
      required: true
    },
    loading: {
      type: Boolean,
      default: false
    }
  },
  data () {
    return {
      actions: [],
      schedules: [],
      loadingActions: false,
      saving: false,
      form: { action: null, intervalhours: 24 },
      columns: [
        { title: this.$t('label.action'), dataIndex: 'action' },
        { title: this.$t('label.siteconnection.interval'), dataIndex: 'intervalhours' },
        { title: this.$t('label.siteconnection.next.run'), dataIndex: 'nextrun' },
        { title: this.$t('label.siteconnection.last.run'), dataIndex: 'lastrun' },
        { title: this.$t('label.enabled'), dataIndex: 'enabled' },
        { key: 'actions', title: '' }
      ]
    }
  },
  computed: {
    schedulableActions () {
      return this.actions.filter(a => !a.disruptive || isAdmin())
    }
  },
  created () {
    this.fetchActions()
    this.fetchSchedules()
  },
  methods: {
    actionName (id) {
      const a = this.actions.find(x => x.id === id)
      return a ? a.name : id
    },
    fetchActions () {
      this.loadingActions = true
      getAPI('listSiteConnectionActions', { id: this.resource.id }).then(json => {
        this.actions = (json.listsiteconnectionactionsresponse.siteconnectionaction || []).filter(a => a.id !== 'check')
      }).catch(() => { this.actions = [] }).finally(() => { this.loadingActions = false })
    },
    fetchSchedules () {
      getAPI('listSiteConnectionSchedules', { siteconnectionid: this.resource.id }).then(json => {
        this.schedules = json.listsiteconnectionschedulesresponse.siteconnectionschedule || []
      }).catch(error => this.$notifyError(error))
    },
    create () {
      this.saving = true
      postAPI('createSiteConnectionSchedule', { id: this.resource.id, action: this.form.action, intervalhours: this.form.intervalhours }).then(() => {
        this.form.action = null
        this.fetchSchedules()
      }).catch(error => this.$notifyError(error)).finally(() => { this.saving = false })
    },
    update (record, params) {
      postAPI('updateSiteConnectionSchedule', { id: record.id, ...params }).then(() => this.fetchSchedules()).catch(error => this.$notifyError(error))
    },
    remove (record) {
      postAPI('deleteSiteConnectionSchedule', { id: record.id }).then(() => this.fetchSchedules()).catch(error => this.$notifyError(error))
    }
  }
}
</script>
