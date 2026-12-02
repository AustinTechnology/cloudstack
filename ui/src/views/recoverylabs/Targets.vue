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
    <a-card :bordered="false">
      <div style="display: flex; justify-content: space-between; margin-bottom: 12px">
        <a-button type="link" @click="load"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
        <a-button type="primary" @click="openAdd"><plus-outlined /> {{ $t('label.recoverylabs.target.add') }}</a-button>
      </div>
      <a-table
        size="small"
        :loading="loading"
        :columns="columns"
        :dataSource="rows"
        :rowKey="(r) => r.id"
        :pagination="false"
        :expandedRowKeys="expanded"
        @expand="onExpand">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'name'">
            <strong>{{ record.name }}</strong>
            <a-tag style="margin-left: 8px">{{ record.kind }}</a-tag>
            <div class="sub">{{ $t('label.recoverylabs.target.id') }} {{ record.targetid }}</div>
          </template>
          <template v-else-if="column.dataIndex === 'clustername'">
            <a-tooltip v-if="record.clusterid" :title="record.clusterid">{{ record.clustername }}</a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'range'">{{ record.vmidmin }}-{{ record.vmidmax }}</template>
          <template v-else-if="column.dataIndex === 'readiness'">
            <a-tag :color="color(record.readiness)">{{ record.readiness }}</a-tag>
            <span v-if="record.lasttested" class="sub">{{ $toLocaleDate(record.lasttested) }}</span>
            <div v-if="record.readiness !== 'Unknown'" class="sub">{{ summary(record) }}</div>
          </template>
          <template v-else-if="column.key === 'actions'">
            <a-button size="small" :loading="testing === record.id" @click="test(record)"><check-outlined /> {{ $t('label.recoverylabs.target.test') }}</a-button>
            <a-button size="small" style="margin-left: 6px" @click="openEdit(record)"><edit-outlined /></a-button>
            <a-popconfirm :title="$t('message.recoverylabs.target.delete')" @confirm="remove(record)">
              <a-button size="small" danger style="margin-left: 6px"><delete-outlined /></a-button>
            </a-popconfirm>
          </template>
        </template>
        <template #expandedRowRender="{ record }">
          <div v-if="!checksOf(record).length" class="sub">{{ $t('label.recoverylabs.target.untested') }}</div>
          <div v-else>
            <p v-if="record.nodes" class="sub">{{ $t('label.recoverylabs.target.nodes') }}: {{ record.nodes }}</p>
            <ul class="checks">
              <li v-for="(c, i) in checksOf(record)" :key="i">
                <a-tag :color="levels[c.level].color">{{ c.level }}</a-tag>{{ c.text }}
              </li>
            </ul>
          </div>
        </template>
      </a-table>
    </a-card>

    <a-modal
      :open="modal.open"
      :title="modal.id ? $t('label.recoverylabs.target.edit') : $t('label.recoverylabs.target.add')"
      :confirmLoading="modal.saving"
      :okText="$t('label.ok')"
      :cancelText="$t('label.cancel')"
      width="680px"
      @ok="save"
      @cancel="modal.open = false">
      <a-form layout="vertical" :model="form">
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item :label="$t('label.name')"><a-input v-model:value="form.name" /></a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="$t('label.recoverylabs.target.cluster')">
              <a-select v-model:value="form.clusterid" allowClear showSearch optionFilterProp="label" :options="clusters" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item :label="$t('label.recoverylabs.target.pveapi')"><a-input v-model:value="form.pveapi" placeholder="https://p3-hv03.example:8006" /></a-form-item>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item :label="$t('label.recoverylabs.target.tokenid')"><a-input v-model:value="form.tokenid" placeholder="user@realm!tokenname" /></a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="$t('label.recoverylabs.target.tokensecret')" :extra="modal.id ? $t('label.recoverylabs.target.secret.keep') : ''">
              <a-input-password v-model:value="form.tokensecret" autocomplete="new-password" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item><a-checkbox v-model:checked="form.validatessl">{{ $t('label.recoverylabs.target.validatessl') }}</a-checkbox></a-form-item>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.pool')"><a-input v-model:value="form.pool" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.vmidmin')"><a-input-number v-model:value="form.vmidmin" style="width: 100%" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.vmidmax')"><a-input-number v-model:value="form.vmidmax" style="width: 100%" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.tag')"><a-input v-model:value="form.tag" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.bridge')"><a-input v-model:value="form.bridge" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.recoverylabs.target.maxruns')"><a-input-number v-model:value="form.maxconcurrentruns" :min="1" :max="10" style="width: 100%" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="12"><a-form-item :label="$t('label.recoverylabs.target.staging')"><a-input v-model:value="form.stagingstorage" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item :label="$t('label.recoverylabs.target.restorestorage')"><a-input v-model:value="form.restorestorage" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="12"><a-form-item :label="$t('label.recoverylabs.target.verifiertemplate')"><a-input v-model:value="form.verifiertemplate" /></a-form-item></a-col>
          <a-col :span="12">
            <a-form-item :label="$t('label.recoverylabs.target.worker')" :extra="$t('label.recoverylabs.target.worker.hint')">
              <a-select v-model:value="form.workerid" allowClear :options="workers" />
            </a-form-item>
          </a-col>
        </a-row>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { LEVELS, parseChecks, countChecks, readinessColor, formFor, paramsFor, rootOf } from './targets'

// Recovery Labs -> Targets (DESIGN 3.2, 12.2): the places labs run. A target is added with its lab API token (write-only), tested, and shown with the reasons
// of each check. The token secret is sent only on add or when it is changed; it is never shown.
export default {
  name: 'RecoveryLabsTargets',
  data () {
    return {
      rows: [],
      loading: false,
      testing: null,
      expanded: [],
      clusters: [],
      workers: [],
      levels: LEVELS,
      form: formFor(null),
      modal: { open: false, id: null, saving: false }
    }
  },
  computed: {
    columns () {
      return [
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.cluster'), dataIndex: 'clustername' },
        { title: this.$t('label.recoverylabs.target.pveapi'), dataIndex: 'pveapi' },
        { title: this.$t('label.recoverylabs.target.pool'), dataIndex: 'pool' },
        { title: this.$t('label.recoverylabs.target.vmidrange'), dataIndex: 'range' },
        { title: this.$t('label.recoverylabs.target.staging'), dataIndex: 'stagingstorage' },
        { title: this.$t('label.recoverylabs.target.driver'), dataIndex: 'driver' },
        { title: this.$t('label.recoverylabs.target.readiness'), dataIndex: 'readiness' },
        { title: this.$t('label.actions'), key: 'actions' }
      ]
    }
  },
  created () {
    this.load()
  },
  methods: {
    color: readinessColor,
    checksOf (record) {
      return parseChecks(record.readinessdetail)
    },
    summary (record) {
      const n = countChecks(this.checksOf(record))
      return n.fail + ' FAIL, ' + n.warn + ' WARN, ' + n.ok + ' OK'
    },
    load () {
      this.loading = true
      getAPI('listRecoveryLabTargets', {}).then(json => {
        this.rows = rootOf(json, 'listRecoveryLabTargets').recoverylabtarget || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    onExpand (open, record) {
      this.expanded = open ? [...this.expanded, record.id] : this.expanded.filter(k => k !== record.id)
    },
    loadClusters () {
      getAPI('listClusters', { listall: true }).then(json => {
        this.clusters = (rootOf(json, 'listClusters').cluster || []).map(c => ({ value: c.id, label: c.name }))
      }).catch(() => { this.clusters = [] })
    },
    loadWorkers () {
      getAPI('listRecoveryLabWorkers', {}).then(json => {
        this.workers = (rootOf(json, 'listRecoveryLabWorkers').recoverylabworker || []).map(w => ({ value: w.id, label: w.name + ' (' + w.state + ')' }))
      }).catch(() => { this.workers = [] })
    },
    openAdd () {
      this.form = formFor(null)
      this.modal = { open: true, id: null, saving: false }
      this.loadClusters()
      this.loadWorkers()
    },
    openEdit (record) {
      this.form = formFor(record)
      this.modal = { open: true, id: record.id, saving: false }
      this.loadClusters()
      this.loadWorkers()
    },
    save () {
      const cmd = this.modal.id ? 'updateRecoveryLabTarget' : 'addRecoveryLabTarget'
      this.modal.saving = true
      // POST, so the secret is never in a URL
      postAPI(cmd, paramsFor(this.form, this.modal.id)).then(() => {
        this.modal.open = false
        this.form = formFor(null)
        this.load()
      }).catch(error => this.$notifyError(error)).finally(() => { this.modal.saving = false })
    },
    test (record) {
      this.testing = record.id
      postAPI('testRecoveryLabTarget', { id: record.id }).then(json => {
        const t = rootOf(json, 'testRecoveryLabTarget').recoverylabtarget
        this.rows = this.rows.map(r => r.id === record.id ? { ...r, ...t } : r)
        if (!this.expanded.includes(record.id)) {
          this.expanded = [...this.expanded, record.id]
        }
      }).catch(error => this.$notifyError(error)).finally(() => { this.testing = null })
    },
    remove (record) {
      postAPI('deleteRecoveryLabTarget', { id: record.id }).then(() => this.load()).catch(error => this.$notifyError(error))
    }
  }
}
</script>

<style scoped>
.sub {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
}
.checks {
  list-style: none;
  margin: 0;
  padding: 0;
}
.checks li {
  margin-bottom: 4px;
}
</style>
