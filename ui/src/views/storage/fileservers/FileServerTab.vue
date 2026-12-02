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
  <a-spin :spinning="loading">
    <a-alert
      v-if="running.length"
      type="info"
      showIcon
      style="margin-bottom: 12px"
      :message="$t('message.fileserver.jobs.running', { n: running.length, kinds: running.map(j => j.kind).join(', ') })" />
    <a-alert
      v-if="resource.state === 'Destroyed'"
      type="warning"
      showIcon
      style="margin-bottom: 12px"
      :message="$t('message.fileserver.destroyed')" />
    <a-tabs
      :activeKey="currentTab"
      :tabPosition="device === 'mobile' ? 'top' : 'left'"
      :animated="false"
      @change="t => currentTab = t">
      <a-tab-pane :tab="$t('label.details')" key="details">
        <DetailsTab :resource="resource" :loading="loading" />
      </a-tab-pane>
      <a-tab-pane v-if="'listFileShares' in apis" :tab="$t('label.fileserver.shares')" key="shares">
        <shares-tab :server="resource" :refreshKey="tick" />
      </a-tab-pane>
      <a-tab-pane v-if="'listFileServerSnapshots' in apis" :tab="$t('label.fileserver.snapshots')" key="snapshots">
        <snapshots-tab :server="resource" :refreshKey="tick" />
      </a-tab-pane>
      <a-tab-pane :tab="$t('label.fileserver.directory')" key="directory">
        <directory-tab :server="resource" :refreshKey="tick" @changed="parentFetchData" />
      </a-tab-pane>
      <a-tab-pane :tab="$t('label.access')" key="access">
        <connect-info :server="resource" />
      </a-tab-pane>
      <a-tab-pane v-if="'listFileServerHistory' in apis" :tab="$t('label.fileserver.history')" key="history">
        <history-tab :server="resource" :refreshKey="tick" />
      </a-tab-pane>
    </a-tabs>
  </a-spin>
</template>

<script>
import { mixinDevice } from '@/utils/mixin.js'
import DetailsTab from '@/components/view/DetailsTab'
import { listJobs } from './fileServerApi'
import SharesTab from './SharesTab.vue'
import SnapshotsTab from './SnapshotsTab.vue'
import DirectoryTab from './DirectoryTab.vue'
import HistoryTab from './HistoryTab.vue'
import ConnectInfo from './ConnectInfo.vue'

// The file server detail page (DESIGN 4-9): Details, Shares, Snapshots, Directory, Access, History. While a file server job is Running the page
// refreshes every 15 s (DESIGN 7.2), which also reloads the open tab through the refresh key.
export default {
  name: 'FileServerTab',
  components: { DetailsTab, SharesTab, SnapshotsTab, DirectoryTab, HistoryTab, ConnectInfo },
  mixins: [mixinDevice],
  props: {
    resource: { type: Object, required: true },
    loading: { type: Boolean, default: false }
  },
  inject: ['parentFetchData'],
  data () {
    return { currentTab: 'details', running: [], tick: 0, timer: null }
  },
  computed: {
    apis () { return this.$store.getters.apis }
  },
  watch: {
    'resource.id' () { this.running = []; this.poll() }
  },
  created () {
    this.poll()
  },
  beforeUnmount () {
    clearTimeout(this.timer)
    this.timer = null
    this.gone = true
  },
  methods: {
    poll () {
      clearTimeout(this.timer)
      if (this.gone || !('listFileServerJobs' in this.apis)) return
      const id = this.resource.id
      listJobs(id, 'Running').then(jobs => {
        const was = this.running.length
        this.running = jobs
        if (jobs.length || was) {
          this.tick++
          this.parentFetchData()
        }
      }).catch(() => {}).finally(() => {
        if (!this.gone) this.timer = setTimeout(this.poll, this.running.length ? 15000 : 30000)
      })
    }
  }
}
</script>
