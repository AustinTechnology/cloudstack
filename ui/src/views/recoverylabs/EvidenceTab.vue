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
    <a-alert
      v-if="!busy && !items.length"
      type="info"
      show-icon
      :message="$t('label.recoverylabs.evidence.none')"
      :description="$t('message.recoverylabs.evidence.none')" />

    <template v-for="g in grouped.vms" :key="g.vm">
      <h3 style="margin-top: 16px">{{ g.vm }}</h3>
      <div v-if="g.screenshots.length" class="rl-shots">
        <a-card v-for="s in g.screenshots" :key="s.id" size="small" class="rl-shot" :bordered="true">
          <template #title>
            {{ $t('label.recoverylabs.screenshot') }}
            <a-tag v-if="s.blank" color="orange">{{ $t('label.recoverylabs.blank') }}</a-tag>
            <a-tag v-if="s.purged">{{ $t('label.recoverylabs.purged') }}</a-tag>
          </template>
          <div v-if="images[s.id]" class="rl-shot-img">
            <a :href="images[s.id]" target="_blank" rel="noopener"><img :src="images[s.id]" :alt="s.name" /></a>
          </div>
          <div v-else-if="s.purged" class="sub">{{ $t('message.recoverylabs.evidence.purged') }}</div>
          <a-button v-else size="small" :loading="loadingImage[s.id]" @click="show(s)">{{ $t('label.recoverylabs.show') }}</a-button>
          <div class="sub" style="margin-top: 6px">
            {{ $toLocaleDate(s.captured) }} · {{ formatSize(s.size) }} · sha256
            <a-tooltip :title="s.sha256"><span>{{ shortHash(s.sha256) }}</span></a-tooltip>
          </div>
          <a-button v-if="!s.purged" type="link" size="small" @click="download(s)"><download-outlined /> {{ $t('label.download') }}</a-button>
        </a-card>
      </div>

      <a-table
        v-if="g.files.length"
        size="small"
        :columns="fileColumns"
        :dataSource="g.files"
        :rowKey="(e) => e.id"
        :pagination="false">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'path'">
            <span style="word-break: break-all">{{ record.path || record.name }}</span>
          </template>
          <template v-else-if="column.dataIndex === 'method'">
            <a-tag :color="isWeaker(record) ? 'orange' : 'green'">{{ methodLabel(record.method) }}</a-tag>
            <div v-if="isWeaker(record) && record.source" class="sub">{{ record.source }}</div>
          </template>
          <template v-else-if="column.dataIndex === 'proof'">
            {{ fileSummary(record) }}
            <a-tooltip v-if="record.filesha256" :title="record.filesha256"><info-circle-outlined /></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'stored'">
            <a-tag v-if="record.purged">{{ $t('label.recoverylabs.purged') }}</a-tag>
            <template v-else>
              {{ formatSize(record.size) }}
              <a-tooltip :title="record.sha256"><span class="sub">{{ shortHash(record.sha256) }}</span></a-tooltip>
            </template>
          </template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a-button v-if="!record.purged" type="link" size="small" @click="download(record)"><download-outlined /> {{ $t('label.download') }}</a-button>
          </template>
        </template>
      </a-table>
    </template>

    <template v-if="grouped.runLevel.length">
      <h3 style="margin-top: 16px">{{ $t('label.recoverylabs.manifest') }}</h3>
      <p class="sub">{{ $t('message.recoverylabs.manifest') }}</p>
      <div v-for="m in grouped.runLevel" :key="m.id" style="margin-bottom: 4px">
        <strong>{{ m.name }}</strong> · {{ formatSize(m.size) }} · sha256 <a-tooltip :title="m.sha256"><code>{{ shortHash(m.sha256, 20) }}</code></a-tooltip>
        <a-tag v-if="resource.manifestsha256 && resource.manifestsha256 === m.sha256" color="green">{{ $t('label.recoverylabs.matches.run') }}</a-tag>
        <a-tag v-else-if="resource.manifestsha256" color="red">{{ $t('label.recoverylabs.differs.run') }}</a-tag>
        <a-button v-if="!m.purged" type="link" size="small" @click="download(m)"><download-outlined /> {{ $t('label.download') }}</a-button>
      </div>
    </template>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { downloadTarget, fileSummary, formatSize, groupByVm, isWeaker, methodLabel, shortHash } from '@/views/recoverylabs/evidence'

export default {
  name: 'RecoveryLabsEvidenceTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      items: [],
      busy: false,
      images: {},
      loadingImage: {},
      fileColumns: [
        { title: this.$t('label.recoverylabs.file'), dataIndex: 'path' },
        { title: this.$t('label.recoverylabs.how'), dataIndex: 'method', width: 280 },
        { title: this.$t('label.recoverylabs.proof'), dataIndex: 'proof', width: 260 },
        { title: this.$t('label.recoverylabs.stored'), dataIndex: 'stored', width: 200 },
        { title: '', dataIndex: 'actions', width: 120 }
      ]
    }
  },
  computed: {
    grouped () {
      return groupByVm(this.items)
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
    formatSize,
    shortHash,
    methodLabel,
    isWeaker,
    fileSummary,
    fetch () {
      this.busy = true
      return getAPI('listRecoveryLabEvidence', { runid: this.resource.id }).then(json => {
        this.items = json.listrecoverylabevidenceresponse.recoverylabevidence || []
        // The screenshots are the main proof: show up to a dozen without a click
        this.items.filter(e => e.kind === 'screenshot' && !e.purged).slice(0, 12).forEach(e => this.show(e))
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    fetchContent (e) {
      // POST: the response may carry up to 16 MiB of Base64, which does not belong in a URL
      return postAPI('downloadRecoveryLabEvidence', { id: e.id }).then(json => json.downloadrecoverylabevidenceresponse)
    },
    show (e) {
      this.loadingImage = { ...this.loadingImage, [e.id]: true }
      return this.fetchContent(e).then(r => {
        const t = downloadTarget(r)
        if (t) this.images = { ...this.images, [e.id]: t.url || t.dataUrl }
      }).catch(error => this.$notifyError(error)).finally(() => { this.loadingImage = { ...this.loadingImage, [e.id]: false } })
    },
    download (e) {
      return this.fetchContent(e).then(r => {
        const t = downloadTarget(r)
        if (!t) return
        const a = document.createElement('a')
        a.href = t.url || t.dataUrl
        a.download = t.filename || e.name
        a.rel = 'noopener'
        document.body.appendChild(a)
        a.click()
        document.body.removeChild(a)
      }).catch(error => this.$notifyError(error))
    }
  }
}
</script>

<style scoped>
.rl-shots {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 12px;
}

.rl-shot {
  width: 320px;
}

.rl-shot-img img {
  max-width: 100%;
  border: 1px solid #d9d9d9;
}

.sub {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
}
</style>
