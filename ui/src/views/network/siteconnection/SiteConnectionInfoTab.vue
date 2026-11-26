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
    <a-alert
      v-if="resource.state"
      :type="{ Connected: 'success', Down: 'error', Issue: 'warning', Maintenance: 'info' }[resource.state] || 'info'"
      show-icon
      :message="resource.state + (resource.statechanged ? ' ' + $t('label.since') + ' ' + $toLocaleDate(resource.statechanged) : '')"
      :description="resource.statereason + (resource.pingrtt != null ? ' - ping ' + resource.pingrtt + ' ms' : '')"
      style="margin-bottom: 16px" />
    <h4>{{ $t('label.siteconnection.maintenance') }}</h4>
    <a-table
      size="small"
      :columns="maintenanceColumns"
      :dataSource="maintenance"
      :rowKey="item => item.id"
      :pagination="false"
      :locale="{ emptyText: $t('message.siteconnection.no.maintenance') }"
      style="margin-bottom: 20px">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'start' || column.dataIndex === 'end'">{{ record[column.dataIndex] ? $toLocaleDate(record[column.dataIndex]) : '' }}</template>
      </template>
    </a-table>
    <h4>{{ $t('label.ip.addresses') }}</h4>
    <a-table
      size="small"
      :columns="ipColumns"
      :dataSource="resource.ipaddresses || []"
      :rowKey="item => item.ip"
      :pagination="false"
      style="margin-bottom: 20px" />
    <h4>{{ $t('label.siteconnection.carrier.details') }}</h4>
    <a-table
      size="small"
      :columns="detailColumns"
      :dataSource="detailRows"
      :rowKey="item => item.key"
      :pagination="false" />
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'SiteConnectionInfoTab',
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
      maintenance: [],
      maintenanceColumns: [
        { title: this.$t('label.type'), dataIndex: 'kind' },
        { title: this.$t('label.title'), dataIndex: 'title' },
        { title: this.$t('label.start'), dataIndex: 'start' },
        { title: this.$t('label.end'), dataIndex: 'end' },
        { title: this.$t('label.status'), dataIndex: 'status' }
      ],
      ipColumns: [
        { title: this.$t('label.ipaddress'), dataIndex: 'ip' },
        { title: this.$t('label.type'), dataIndex: 'type' },
        { title: this.$t('label.siteconnection.rdns'), dataIndex: 'rdns' }
      ],
      detailColumns: [
        { title: this.$t('label.name'), dataIndex: 'key', width: '35%' },
        { title: this.$t('label.value'), dataIndex: 'value' }
      ]
    }
  },
  created () {
    getAPI('listSiteConnectionMaintenance', { siteconnectionid: this.resource.id }).then(json => {
      this.maintenance = json.listsiteconnectionmaintenanceresponse.siteconnectionmaintenance || []
    }).catch(() => { this.maintenance = [] })
  },
  computed: {
    detailRows () {
      const details = this.resource.details || {}
      return Object.keys(details).sort().map(key => ({ key, value: details[key] }))
    }
  }
}
</script>
