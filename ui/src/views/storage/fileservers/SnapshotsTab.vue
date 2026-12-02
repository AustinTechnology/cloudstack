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
    <a-card size="small" :title="$t('label.fileserver.snapshot.policy')" :loading="policyLoading" style="margin-bottom: 16px">
      <template #extra>
        <a-button v-if="canManage" size="small" @click="editPolicy = true">
          <template #icon><edit-outlined /></template>{{ $t('label.edit') }}
        </a-button>
      </template>
      <div v-if="policy">
        <p>{{ policySummary }}</p>
        <p class="hint">
          {{ $t('label.fileserver.snapshot.keep', { hourly: policy.keephourly, daily: policy.keepdaily, weekly: policy.keepweekly }) }}
          <span v-if="policy.nextrun"> · {{ $t('label.fileserver.snapshot.next') }}: {{ $toLocaleDate(policy.nextrun) }}</span>
          <span v-if="policy.lastsuccess"> · {{ $t('label.fileserver.snapshot.last') }}: {{ $toLocaleDate(policy.lastsuccess) }}</span>
        </p>
        <a-alert v-if="policy.failedruns > 0" type="warning" showIcon :message="$t('message.fileserver.snapshot.failed.runs', { n: policy.failedruns })" />
      </div>
    </a-card>

    <div class="toolbar">
      <a-button v-if="canManage" type="primary" :disabled="server.state !== 'Ready'" @click="takeSnapshot">
        <template #icon><camera-outlined /></template>{{ $t('label.fileserver.snapshot.take') }}
      </a-button>
      <a-button @click="load"><template #icon><reload-outlined /></template>{{ $t('label.refresh') }}</a-button>
    </div>
    <a-table
size="small"
:loading="loading"
:columns="columns"
:dataSource="snapshots"
:pagination="{ pageSize: 20 }"
rowKey="id">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'created'">{{ $toLocaleDate(record.created) }}</template>
        <template v-else-if="column.key === 'state'">
          <a-badge :status="badge(record.state)" :text="record.state" />
        </template>
        <template v-else-if="column.key === 'actions'">
          <a-tooltip :title="$t('label.fileserver.snapshot.restore')">
            <a-button v-if="canRestore && record.state === 'ready'" size="small" @click="restoring = record">
              <template #icon><undo-outlined /></template>
            </a-button>
          </a-tooltip>
          <a-button v-if="canManage && record.state !== 'creating'" size="small" danger style="margin-left: 4px" @click="confirmDelete(record)">
            <template #icon><delete-outlined /></template>
          </a-button>
        </template>
      </template>
    </a-table>

    <a-modal
      :visible="editPolicy"
      :title="$t('label.fileserver.snapshot.policy')"
      :confirmLoading="saving"
      :okText="$t('label.ok')"
      :cancelText="$t('label.cancel')"
      @ok="savePolicy"
      @cancel="editPolicy = false">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.fileserver.snapshot.schedule')">
          <a-radio-group v-model:value="form.schedule">
            <a-radio-button value="off">{{ $t('label.fileserver.snapshot.schedule.off') }}</a-radio-button>
            <a-radio-button value="hourly">{{ $t('label.fileserver.snapshot.schedule.hourly') }}</a-radio-button>
            <a-radio-button value="daily">{{ $t('label.fileserver.snapshot.schedule.daily') }}</a-radio-button>
          </a-radio-group>
        </a-form-item>
        <a-form-item v-if="form.schedule !== 'off'" :label="$t('label.fileserver.snapshot.hours')">
          <a-select v-model:value="form.hours" :mode="form.schedule === 'daily' ? 'default' : 'multiple'" :options="hourOptions" />
        </a-form-item>
        <a-form-item v-if="form.schedule !== 'off'" :label="$t('label.fileserver.snapshot.days')">
          <a-checkbox-group v-model:value="form.days" :options="dayOptions" />
        </a-form-item>
        <a-form-item v-if="form.schedule !== 'off'" :label="$t('label.fileserver.snapshot.timezone')">
          <a-input v-model:value="form.timezone" />
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item :label="$t('label.fileserver.snapshot.keephourly')"><a-input-number v-model:value="form.keephourly" :min="0" :max="64" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.fileserver.snapshot.keepdaily')"><a-input-number v-model:value="form.keepdaily" :min="0" :max="64" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item :label="$t('label.fileserver.snapshot.keepweekly')"><a-input-number v-model:value="form.keepweekly" :min="0" :max="64" /></a-form-item></a-col>
        </a-row>
        <div class="hint">{{ $t('message.fileserver.snapshot.maxkeep', { max: policy ? policy.maxkeep : 60 }) }}</div>
      </a-form>
    </a-modal>

    <a-modal
      :visible="!!restoring"
      :title="$t('label.fileserver.snapshot.restore')"
      :confirmLoading="saving"
      :okText="$t('label.fileserver.snapshot.restore')"
      :cancelText="$t('label.cancel')"
      @ok="restore"
      @cancel="restoring = null">
      <p>{{ $t('message.fileserver.snapshot.restore') }}</p>
      <a-form layout="vertical">
        <a-form-item :label="$t('label.fileserver.share')">
          <a-select v-model:value="restoreForm.shareid" :options="shareOptions" />
        </a-form-item>
        <a-form-item :label="$t('label.fileserver.snapshot.restore.path')">
          <a-input v-model:value="restoreForm.path" placeholder="Projects/2026" />
          <div class="hint">{{ $t('label.fileserver.snapshot.restore.path.hint') }}</div>
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { Modal } from 'ant-design-vue'
import { postAPI } from '@/api'
import { listSnapshots, getSnapshotPolicy, listShares } from './fileServerApi'
import { csvList, SNAPSHOT_DAYS } from './fileServerModel'

export default {
  name: 'FileServerSnapshotsTab',
  props: {
    server: { type: Object, required: true },
    refreshKey: { type: Number, default: 0 }
  },
  data () {
    return {
      loading: false,
      policyLoading: false,
      saving: false,
      snapshots: [],
      policy: null,
      shares: [],
      editPolicy: false,
      restoring: null,
      form: { schedule: 'hourly', hours: [], days: [], timezone: '', keephourly: 15, keepdaily: 0, keepweekly: 4 },
      restoreForm: { shareid: undefined, path: '' }
    }
  },
  computed: {
    canManage () { return 'createFileServerSnapshot' in this.$store.getters.apis },
    canRestore () { return 'restoreFileShareFromSnapshot' in this.$store.getters.apis },
    columns () {
      return [
        { key: 'created', title: this.$t('label.created') },
        { key: 'kind', dataIndex: 'kind', title: this.$t('label.fileserver.snapshot.kind') },
        { key: 'description', dataIndex: 'description', title: this.$t('label.description') },
        { key: 'gmttoken', dataIndex: 'gmttoken', title: this.$t('label.fileserver.snapshot.token') },
        { key: 'state', title: this.$t('label.state') },
        { key: 'actions', title: '', align: 'right' }
      ]
    },
    dayOptions () { return SNAPSHOT_DAYS.map(d => ({ label: d, value: d })) },
    hourOptions () {
      return Array.from({ length: 24 }, (_, h) => ({ label: String(h).padStart(2, '0') + ':00', value: String(h) }))
    },
    shareOptions () { return this.shares.map(s => ({ label: s.name, value: s.id })) },
    policySummary () {
      const p = this.policy
      if (!p) return ''
      if (p.schedule === 'off') return this.$t('label.fileserver.snapshot.schedule.off')
      return this.$t('label.fileserver.snapshot.schedule.' + p.schedule) + ': ' + csvList(p.hours).map(h => String(h).padStart(2, '0') + ':00').join(', ') +
        ' · ' + p.days + ' · ' + p.timezone + (p.isdefault ? ' (' + this.$t('label.default') + ')' : '')
    }
  },
  watch: {
    refreshKey () { this.load() },
    restoring (v) {
      if (v) {
        this.restoreForm = { shareid: this.shares.length ? this.shares[0].id : undefined, path: '' }
      }
    },
    editPolicy (v) {
      if (v && this.policy) {
        const p = this.policy
        this.form = {
          schedule: p.schedule,
          hours: p.schedule === 'daily' ? csvList(p.hours)[0] : csvList(p.hours),
          days: csvList(p.days),
          timezone: p.timezone,
          keephourly: p.keephourly,
          keepdaily: p.keepdaily,
          keepweekly: p.keepweekly
        }
      }
    }
  },
  created () {
    this.load()
  },
  methods: {
    load () {
      this.loading = true
      this.policyLoading = true
      listSnapshots(this.server.id).then(l => { this.snapshots = l }).catch(e => this.$notifyError(e)).finally(() => { this.loading = false })
      getSnapshotPolicy(this.server.id).then(p => { this.policy = p || null }).catch(() => {}).finally(() => { this.policyLoading = false })
      if (this.canRestore) {
        listShares(this.server.id).then(l => { this.shares = l.filter(s => s.state === 'ready') }).catch(() => {})
      }
    },
    badge (state) {
      return { ready: 'success', creating: 'processing', deleting: 'processing', failed: 'error' }[state] || 'default'
    },
    takeSnapshot () {
      postAPI('createFileServerSnapshot', { fileserverid: this.server.id }).then(json => {
        this.$pollJob({
          jobId: json.createfileserversnapshotresponse.jobid,
          title: this.$t('label.fileserver.snapshot.take'),
          description: this.server.name,
          successMethod: () => this.load(),
          errorMethod: () => this.load()
        })
      }).catch(e => this.$notifyError(e))
    },
    confirmDelete (snap) {
      Modal.confirm({
        title: this.$t('label.fileserver.snapshot.delete'),
        content: this.$t('message.fileserver.snapshot.delete', { token: snap.gmttoken }),
        okType: 'danger',
        okText: this.$t('label.delete'),
        cancelText: this.$t('label.cancel'),
        onOk: () => postAPI('deleteFileServerSnapshot', { id: snap.id }).then(json => {
          this.$pollJob({
            jobId: json.deletefileserversnapshotresponse.jobid,
            title: this.$t('label.fileserver.snapshot.delete'),
            description: snap.gmttoken,
            successMethod: () => this.load(),
            errorMethod: () => this.load()
          })
        }).catch(e => this.$notifyError(e))
      })
    },
    savePolicy () {
      const f = this.form
      const params = { fileserverid: this.server.id, schedule: f.schedule, keephourly: f.keephourly, keepdaily: f.keepdaily, keepweekly: f.keepweekly }
      if (f.schedule !== 'off') {
        params.hours = Array.isArray(f.hours) ? f.hours.join(',') : f.hours
        params.days = f.days.join(',')
        params.timezone = f.timezone
      }
      this.saving = true
      postAPI('updateFileServerSnapshotPolicy', params).then(() => {
        this.editPolicy = false
        this.load()
      }).catch(e => this.$notifyError(e)).finally(() => { this.saving = false })
    },
    restore () {
      if (!this.restoreForm.shareid) return
      const params = { shareid: this.restoreForm.shareid, snapshotid: this.restoring.id }
      if (this.restoreForm.path) params.path = this.restoreForm.path
      this.saving = true
      postAPI('restoreFileShareFromSnapshot', params).then(json => {
        this.$pollJob({
          jobId: json.restorefilesharefromsnapshotresponse.jobid,
          title: this.$t('label.fileserver.snapshot.restore'),
          description: this.restoring.gmttoken,
          successMessage: this.$t('message.fileserver.snapshot.restore.done'),
          successMethod: () => this.load()
        })
        this.restoring = null
      }).catch(e => this.$notifyError(e)).finally(() => { this.saving = false })
    }
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 12px; display: flex; gap: 8px; align-items: center; }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
</style>
