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
    <a-table
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="tickets"
      :rowKey="t => t.id"
      :pagination="false"
      :locale="{ emptyText: $t('message.halopsa.tickets.none.for.resource') }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'id'">
          <router-link :to="{ path: '/halotickets/' + record.id }">{{ record.id }}</router-link>
        </template>
        <template v-if="column.dataIndex === 'created'">{{ record.created ? $toLocaleDate(record.created) : '' }}</template>
        <template v-if="column.dataIndex === 'status'"><a-tag :color="record.open ? 'blue' : 'default'">{{ record.status || (record.open ? $t('label.open') : $t('label.closed')) }}</a-tag></template>
      </template>
    </a-table>
  </div>
</template>

<script>
// The tickets panel of the VM "Halo" tab: tickets linked to this virtual machine that the caller may see (the API applies the customer scope).
import { getAPI } from '@/api'

export default {
  name: 'HaloTicketPanel',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      tickets: [],
      busy: false,
      columns: [
        { title: this.$t('label.id'), dataIndex: 'id', width: 110 },
        { title: this.$t('label.summary'), dataIndex: 'summary' },
        { title: this.$t('label.status'), dataIndex: 'status', width: 160 },
        { title: this.$t('label.created'), dataIndex: 'created', width: 190 }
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
  },
  methods: {
    fetch () {
      this.busy = true
      getAPI('listHaloTickets', { resourceid: this.resource.id, state: 'all' }).then(json => {
        this.tickets = json.listhaloticketsresponse.haloticket || []
      }).catch(() => { this.tickets = [] }).finally(() => { this.busy = false })
    }
  }
}
</script>
