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
      v-if="links.length > 0"
      size="small"
      :loading="busy"
      :columns="columns"
      :dataSource="links"
      :rowKey="l => l.id"
      :pagination="false">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'state'">
          <a-tag :color="stateColor(record.state)">{{ record.state }}</a-tag>
        </template>
        <template v-if="column.dataIndex === 'lastsynced'">{{ record.lastsynced ? $toLocaleDate(record.lastsynced) : '' }}</template>
        <template v-if="column.dataIndex === 'haloassetid'">{{ record.haloassetid || '-' }}</template>
      </template>
    </a-table>
    <a-alert v-else-if="!busy" type="info" show-icon :message="$t('message.halopsa.assets.none')" />
  </div>
</template>

<script>
import { getAPI } from '@/api'

export default {
  name: 'HaloAssetPanel',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      links: [],
      busy: false,
      columns: [
        { title: this.$t('label.halopsa.assets.haloasset'), dataIndex: 'haloassetid', width: 130 },
        { title: this.$t('label.halopsa.assets.haloclient'), dataIndex: 'haloclientid', width: 130 },
        { title: this.$t('label.state'), dataIndex: 'state', width: 120 },
        { title: this.$t('label.halopsa.assets.lastsynced'), dataIndex: 'lastsynced', width: 190 },
        { title: this.$t('label.halopsa.assets.lasterror'), dataIndex: 'lasterror' }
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
      if (!('listHaloAssetLinks' in this.$store.getters.apis)) {
        return
      }
      this.busy = true
      getAPI('listHaloAssetLinks', { resourceid: this.resource.id }).then(json => {
        this.links = json.listhaloassetlinksresponse.haloassetlink || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    stateColor (state) {
      return { active: 'green', pending: 'blue', inactive: 'default', conflict: 'red', orphaned: 'orange' }[state] || 'default'
    }
  }
}
</script>
