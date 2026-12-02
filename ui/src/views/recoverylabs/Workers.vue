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
    <a-card :bordered="false" :title="$t('label.recoverylabs.workers.title')">
      <template #extra>
        <a-button @click="fetchWorkers"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
        <a-button type="primary" style="margin-left: 8px" @click="openAdd"><plus-outlined /> {{ $t('label.recoverylabs.worker.add') }}</a-button>
      </template>
      <p class="sub">{{ $t('message.recoverylabs.workers.intro') }}</p>
      <a-table
        size="small"
        :loading="loading"
        :columns="columns"
        :dataSource="workers"
        :rowKey="(w) => w.id"
        :pagination="false">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'name'">
            <strong>{{ record.name }}</strong>
            <a-tooltip :title="record.id"><span class="sub"> {{ record.sshuser }}@{{ record.host }}:{{ record.port }}</span></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'state'">
            <a-tag :color="workerStateColor(record.state)">{{ record.state }}</a-tag>
            <div v-if="record.lastresult" class="sub">{{ record.lastresult }}</div>
            <div v-if="nextStep(record)" class="sub">{{ nextStep(record) }}</div>
          </template>
          <template v-else-if="column.dataIndex === 'hostkey'">
            <a-tooltip v-if="record.hostkey" :title="record.hostkey"><code>{{ record.hostkeyfingerprint }}</code></a-tooltip>
            <span v-else class="sub">{{ $t('label.recoverylabs.unpinned') }}</span>
          </template>
          <template v-else-if="column.dataIndex === 'pyz'">
            <a-tooltip v-if="record.pyzsha256" :title="record.pyzsha256"><code>{{ shortHash(record.pyzsha256, 16) }}</code></a-tooltip>
            <span v-else class="sub">{{ $t('label.recoverylabs.unpinned') }}</span>
            <div v-if="record.runningpyzsha256 && record.runningpyzsha256 !== record.pyzsha256" class="sub">
              {{ $t('label.recoverylabs.running') }} <code>{{ shortHash(record.runningpyzsha256, 16) }}</code>
            </div>
          </template>
          <template v-else-if="column.dataIndex === 'lasttested'">{{ record.lasttested ? $toLocaleDate(record.lasttested) : '' }}</template>
          <template v-else-if="column.dataIndex === 'actions'">
            <a-button size="small" :loading="busyId === record.id" @click="test(record, false)">{{ $t('label.test') }}</a-button>
            <a-popconfirm
              v-if="!record.hostkey || !record.pyzsha256"
              :title="$t('message.recoverylabs.worker.pin')"
              @confirm="test(record, true)">
              <a-button size="small" style="margin-left: 4px">{{ $t('label.recoverylabs.worker.pin') }}</a-button>
            </a-popconfirm>
            <a-button size="small" style="margin-left: 4px" @click="openEdit(record)">{{ $t('label.edit') }}</a-button>
            <a-popconfirm :title="$t('message.recoverylabs.worker.delete')" @confirm="remove(record)">
              <a-button size="small" danger style="margin-left: 4px">{{ $t('label.delete') }}</a-button>
            </a-popconfirm>
          </template>
        </template>
        <template #expandedRowRender="{ record }">
          <p><strong>{{ $t('label.recoverylabs.install.line') }}</strong></p>
          <p class="sub">{{ $t('message.recoverylabs.install.line') }}</p>
          <a-textarea :value="record.installline" :rows="3" readonly />
          <a-button size="small" style="margin: 6px 0" @click="copy(record.installline)"><copy-outlined /> {{ $t('label.copy') }}</a-button>
          <p v-if="record.capabilities" class="sub">{{ $t('label.recoverylabs.capabilities') }}: {{ record.capabilities }}</p>
        </template>
      </a-table>
    </a-card>

    <a-card :bordered="false" :title="$t('label.recoverylabs.store.title')" style="margin-top: 12px">
      <template #extra>
        <a-button :loading="storeTesting" @click="testStore"><check-outlined /> {{ $t('label.recoverylabs.store.test') }}</a-button>
        <a-button type="primary" style="margin-left: 8px" @click="openStore"><edit-outlined /> {{ $t('label.edit') }}</a-button>
      </template>
      <a-descriptions size="small" :column="1" bordered>
        <a-descriptions-item :label="$t('label.recoverylabs.store.endpoint')">{{ store.endpoint || '—' }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.recoverylabs.store.publicendpoint')">
          {{ store.publicendpoint || '—' }}
          <span class="sub"> ({{ store.downloadmode === 'presigned' ? $t('label.recoverylabs.store.presigned') : $t('label.recoverylabs.store.streamed') }})</span>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('label.recoverylabs.store.bucket')">{{ store.bucket }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.recoverylabs.store.region')">{{ store.region || '—' }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.recoverylabs.store.keys')">
          <a-tag :color="store.hasaccesskey ? 'green' : 'red'">{{ $t('label.recoverylabs.store.accesskey') }}</a-tag>
          <a-tag :color="store.hassecretkey ? 'green' : 'red'">{{ $t('label.recoverylabs.store.secretkey') }}</a-tag>
          <span class="sub"> {{ $t('message.recoverylabs.store.keys') }}</span>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('label.recoverylabs.store.lasttest')">
          {{ store.lastresult || '—' }}
          <span v-if="store.lasttested" class="sub"> {{ $toLocaleDate(store.lasttested) }}</span>
        </a-descriptions-item>
      </a-descriptions>
    </a-card>

    <a-modal
      :visible="workerModal"
      :title="editing ? $t('label.recoverylabs.worker.edit') : $t('label.recoverylabs.worker.add')"
      :confirmLoading="saving"
      @ok="saveWorker"
      @cancel="workerModal = false">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.name')" required><a-input v-model:value="form.name" placeholder="rl-worker-p3" /></a-form-item>
        <a-form-item :label="$t('label.host')" required><a-input v-model:value="form.host" /></a-form-item>
        <a-form-item :label="$t('label.port')"><a-input-number v-model:value="form.port" :min="1" :max="65535" /></a-form-item>
        <a-form-item :label="$t('label.recoverylabs.worker.sshuser')"><a-input v-model:value="form.sshuser" placeholder="rlworker" /></a-form-item>
        <a-form-item :label="$t('label.recoverylabs.worker.hostkey')" :extra="$t('message.recoverylabs.worker.hostkey')">
          <a-textarea v-model:value="form.hostkey" :rows="2" placeholder="ssh-ed25519 AAAA..." />
        </a-form-item>
        <a-form-item :label="$t('label.recoverylabs.worker.pyz')" :extra="$t('message.recoverylabs.worker.pyz')">
          <a-input v-model:value="form.pyzsha256" placeholder="sha256sum rl-worker.pyz" />
        </a-form-item>
        <a-form-item v-if="editing">
          <a-checkbox v-model:checked="form.rotatekey">{{ $t('label.recoverylabs.worker.rotate') }}</a-checkbox>
        </a-form-item>
      </a-form>
    </a-modal>

    <a-modal
      :visible="storeModal"
      :title="$t('label.recoverylabs.store.title')"
      :confirmLoading="saving"
      @ok="saveStore"
      @cancel="storeModal = false">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.recoverylabs.store.endpoint')"><a-input v-model:value="storeForm.endpoint" placeholder="https://rgw.example:443" /></a-form-item>
        <a-form-item :label="$t('label.recoverylabs.store.publicendpoint')" :extra="$t('message.recoverylabs.store.publicendpoint')">
          <a-input v-model:value="storeForm.publicendpoint" @input="touched.publicendpoint = true" />
        </a-form-item>
        <a-form-item :label="$t('label.recoverylabs.store.region')"><a-input v-model:value="storeForm.region" placeholder="us-east-1" /></a-form-item>
        <a-form-item><a-checkbox v-model:checked="storeForm.validatessl">{{ $t('label.recoverylabs.store.validatessl') }}</a-checkbox></a-form-item>
        <a-form-item :label="$t('label.recoverylabs.store.accesskey')" :extra="$t('message.recoverylabs.store.keys')">
          <a-input-password v-model:value="storeForm.accesskey" autocomplete="off" />
        </a-form-item>
        <a-form-item :label="$t('label.recoverylabs.store.secretkey')">
          <a-input-password v-model:value="storeForm.secretkey" autocomplete="off" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { shortHash, storeParams, workerNextStep, workerStateColor } from '@/views/recoverylabs/evidence'

const blankWorker = () => ({ name: '', host: '', port: 22, sshuser: '', hostkey: '', pyzsha256: '', rotatekey: false })
const blankStore = (s = {}) => ({ endpoint: s.endpoint || '', publicendpoint: s.publicendpoint || '', region: s.region || '', validatessl: s.validatessl !== false, accesskey: '', secretkey: '' })

export default {
  name: 'RecoveryLabsWorkers',
  data () {
    return {
      workers: [],
      loading: false,
      busyId: null,
      saving: false,
      workerModal: false,
      storeModal: false,
      editing: null,
      form: blankWorker(),
      store: {},
      storeForm: blankStore(),
      touched: {},
      storeTesting: false,
      columns: [
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.state'), dataIndex: 'state', width: 320 },
        { title: this.$t('label.recoverylabs.worker.hostkey'), dataIndex: 'hostkey', width: 260 },
        { title: this.$t('label.recoverylabs.worker.pyz'), dataIndex: 'pyz', width: 200 },
        { title: this.$t('label.recoverylabs.lasttested'), dataIndex: 'lasttested', width: 170 },
        { title: '', dataIndex: 'actions', width: 300 }
      ]
    }
  },
  created () {
    this.fetchWorkers()
    this.fetchStore()
  },
  methods: {
    shortHash,
    workerStateColor,
    nextStep: workerNextStep,
    fetchWorkers () {
      this.loading = true
      getAPI('listRecoveryLabWorkers', {}).then(json => {
        this.workers = json.listrecoverylabworkersresponse.recoverylabworker || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.loading = false })
    },
    fetchStore () {
      // settingsonly: the saved settings, no connection to the bucket
      return getAPI('testRecoveryLabEvidenceStore', { settingsonly: true }).then(json => {
        this.store = json.testrecoverylabevidencestoreresponse || {}
      }).catch(error => this.$notifyError(error))
    },
    openAdd () {
      this.editing = null
      this.form = blankWorker()
      this.workerModal = true
    },
    openEdit (w) {
      this.editing = w
      this.form = { ...blankWorker(), name: w.name, host: w.host, port: w.port, sshuser: w.sshuser, hostkey: w.hostkey || '', pyzsha256: w.pyzsha256 || '' }
      this.workerModal = true
    },
    saveWorker () {
      const f = this.form
      const args = { name: f.name, host: f.host, port: f.port, sshuser: f.sshuser || undefined, hostkey: f.hostkey || undefined, pyzsha256: f.pyzsha256 || undefined }
      let call
      if (this.editing) {
        call = postAPI('updateRecoveryLabWorker', { id: this.editing.id, ...args, rotatekey: f.rotatekey || undefined })
      } else {
        call = postAPI('addRecoveryLabWorker', args)
      }
      this.saving = true
      return call.then(() => {
        this.workerModal = false
        this.$message.success(this.$t('label.recoverylabs.saved'))
        this.fetchWorkers()
      }).catch(error => this.$notifyError(error)).finally(() => { this.saving = false })
    },
    test (w, pin) {
      this.busyId = w.id
      return postAPI('testRecoveryLabWorker', { id: w.id, pin: pin || undefined }).then(() => this.fetchWorkers())
        .catch(error => this.$notifyError(error)).finally(() => { this.busyId = null })
    },
    remove (w) {
      return postAPI('deleteRecoveryLabWorker', { id: w.id }).then(() => this.fetchWorkers()).catch(error => this.$notifyError(error))
    },
    copy (text) {
      if (navigator.clipboard) navigator.clipboard.writeText(text)
    },
    openStore () {
      this.storeForm = blankStore(this.store)
      this.touched = {}
      this.storeModal = true
    },
    saveStore () {
      this.saving = true
      // POST: the keys never travel in a URL
      return postAPI('updateRecoveryLabEvidenceStore', storeParams(this.storeForm, this.touched)).then(() => {
        this.storeModal = false
        this.$message.success(this.$t('label.recoverylabs.saved'))
        return this.fetchStore()
      }).catch(error => this.$notifyError(error)).finally(() => { this.saving = false })
    },
    testStore () {
      this.storeTesting = true
      getAPI('testRecoveryLabEvidenceStore', {}).then(json => {
        this.store = json.testrecoverylabevidencestoreresponse || {}
      }).catch(error => this.$notifyError(error)).finally(() => { this.storeTesting = false })
    }
  }
}
</script>

<style scoped>
.sub {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
}
</style>
