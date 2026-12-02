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
    <a-descriptions size="small" bordered :column="1" style="margin-bottom: 16px">
      <a-descriptions-item :label="$t('label.state')">
        <a-badge :status="badge" :text="$t(directoryLabel)" />
      </a-descriptions-item>
      <a-descriptions-item :label="$t('label.fileserver.realm')">{{ server.realm }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.fileserver.netbiosdomain')">{{ server.netbiosdomain }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.fileserver.fqdn')">{{ server.fqdn }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.fileserver.ou')">{{ server.ou }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.fileserver.dnsservers')">{{ server.dnsservers }}</a-descriptions-item>
    </a-descriptions>

    <a-alert
      v-if="job"
      :type="job.state === 'Running' ? 'info' : job.state === 'Completed' ? 'success' : 'error'"
      showIcon
      style="margin-bottom: 12px"
      :message="jobMessage"
      :description="job.state !== 'Running' && job.state !== 'Completed' ? job.result : ''" />

    <div class="toolbar">
      <a-button v-if="canJoin" type="primary" :disabled="busy" @click="openJoin">
        <template #icon><login-outlined /></template>
        {{ server.directorystate === 'not_joined' ? $t('label.fileserver.directory.join') : $t('label.fileserver.directory.rejoin') }}
      </a-button>
      <a-button v-if="canTest" :loading="testing" :disabled="busy" @click="runTest">
        <template #icon><check-circle-outlined /></template>{{ $t('label.fileserver.directory.test') }}
      </a-button>
      <a-button v-if="canLeave && server.directorystate !== 'not_joined'" danger :disabled="busy" @click="showLeave = true">
        <template #icon><logout-outlined /></template>{{ $t('label.fileserver.directory.leave') }}
      </a-button>
    </div>

    <a-alert v-if="server.state !== 'Ready'" type="warning" showIcon :message="$t('message.fileserver.directory.server.notready')" style="margin-bottom: 12px" />

    <div v-if="test">
      <a-alert
        :type="test.passed ? 'success' : 'warning'"
        showIcon
        :message="test.passed ? $t('message.fileserver.directory.test.passed') : test.summary"
        style="margin-bottom: 8px" />
      <a-table size="small" :columns="checkColumns" :dataSource="test.checks" :pagination="false" rowKey="name">
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'passed'">
            <a-badge :status="record.passed ? 'success' : 'error'" :text="record.passed ? $t('label.fileserver.check.pass') : $t('label.fileserver.check.fail')" />
          </template>
          <template v-else-if="column.key === 'detail'">
            {{ record.detail }}
            <div v-if="!record.passed && record.fix" class="fix">{{ record.fix }}</div>
          </template>
        </template>
      </a-table>
    </div>

    <a-modal
      :visible="showJoin"
      :title="$t('label.fileserver.directory.join')"
      :confirmLoading="submitting"
      :okText="$t('label.fileserver.directory.join')"
      :cancelText="$t('label.cancel')"
      @ok="submitJoin"
      @cancel="closeJoin">
      <a-alert type="info" showIcon :message="$t('message.fileserver.directory.requirements')" style="margin-bottom: 12px" />
      <join-form ref="joinForm" :server="server" />
    </a-modal>

    <a-modal
      :visible="showLeave"
      :title="$t('label.fileserver.directory.leave')"
      :confirmLoading="submitting"
      :okText="$t('label.fileserver.directory.leave')"
      okType="danger"
      :cancelText="$t('label.cancel')"
      @ok="submitLeave"
      @cancel="closeLeave">
      <a-alert type="warning" showIcon :message="$t('message.fileserver.directory.leave.warning')" style="margin-bottom: 12px" />
      <a-form layout="vertical" autocomplete="off">
        <p class="hint">{{ $t('message.fileserver.directory.leave.credentials') }}</p>
        <a-form-item :label="$t('label.username')">
          <a-input v-model:value="leaveForm.username" autocomplete="off" />
        </a-form-item>
        <a-form-item :label="$t('label.password')">
          <a-input-password v-model:value="leaveForm.password" autocomplete="new-password" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import { joinDomain, leaveDomain, testDirectory, listJobs, waitForFileServerJob } from './fileServerApi'
import { DIRECTORY_LABELS, directoryBadge } from './fileServerModel'
import JoinForm from './JoinForm.vue'

export default {
  name: 'FileServerDirectoryTab',
  components: { JoinForm },
  props: {
    server: { type: Object, required: true },
    refreshKey: { type: Number, default: 0 }
  },
  emits: ['changed'],
  data () {
    return {
      testing: false,
      submitting: false,
      showJoin: false,
      showLeave: false,
      test: null,
      job: null,
      watching: false,
      leaveForm: { username: '', password: '' }
    }
  },
  computed: {
    apis () { return this.$store.getters.apis },
    canJoin () { return 'joinFileServerDomain' in this.apis },
    canLeave () { return 'leaveFileServerDomain' in this.apis },
    canTest () { return 'testFileServerDomain' in this.apis },
    busy () { return this.server.directorystate === 'joining' || this.watching || this.server.state !== 'Ready' },
    badge () { return directoryBadge(this.server.directorystate) },
    directoryLabel () { return DIRECTORY_LABELS[this.server.directorystate] || 'label.unknown' },
    checkColumns () {
      return [
        { key: 'name', dataIndex: 'name', title: this.$t('label.name') },
        { key: 'target', dataIndex: 'target', title: this.$t('label.fileserver.check.target') },
        { key: 'passed', title: this.$t('label.result') },
        { key: 'detail', title: this.$t('label.details') }
      ]
    },
    jobMessage () {
      const kind = this.job.kind === 'directory.leave' ? 'leave' : 'join'
      return this.$t('label.fileserver.directory.job.' + kind) + ': ' + this.job.state
    }
  },
  watch: {
    refreshKey () { this.loadJob() }
  },
  created () {
    this.loadJob()
  },
  methods: {
    loadJob () {
      listJobs(this.server.id).then(jobs => {
        const dirJobs = jobs.filter(j => (j.kind || '').startsWith('directory.') && j.kind !== 'directory.test')
          .sort((a, b) => new Date(b.created) - new Date(a.created))
        this.job = dirJobs[0] || null
      }).catch(() => {})
    },
    openJoin () { this.showJoin = true },
    closeJoin () {
      this.showJoin = false
      if (this.$refs.joinForm) this.$refs.joinForm.clear()
    },
    closeLeave () {
      this.showLeave = false
      this.leaveForm = { username: '', password: '' }
    },
    runTest () {
      this.testing = true
      testDirectory(this.server.id, this.server.realm || undefined).then(t => {
        this.test = { ...t, checks: t.checks || [] }
        this.$emit('changed')
      }).catch(e => this.$notifyError(e)).finally(() => { this.testing = false })
    },
    submitJoin () {
      const params = this.$refs.joinForm.params()
      if (!params) return
      this.submitting = true
      const since = Date.now()
      joinDomain({ id: this.server.id, ...params }).then(job => {
        this.closeJoin()
        this.follow(job, 'directory.join', since)
      }).catch(e => this.$notifyError(e)).finally(() => { this.submitting = false })
    },
    submitLeave () {
      const params = { id: this.server.id }
      if (this.leaveForm.username || this.leaveForm.password) {
        if (!this.leaveForm.username || !this.leaveForm.password) {
          this.$message.error(this.$t('message.fileserver.directory.leave.both'))
          return
        }
        params.username = this.leaveForm.username
        params.password = this.leaveForm.password
      }
      this.submitting = true
      const since = Date.now()
      leaveDomain(params).then(job => {
        this.closeLeave()
        this.follow(job, 'directory.leave', since)
      }).catch(e => this.$notifyError(e)).finally(() => { this.submitting = false })
    },
    follow (job, kind, since) {
      this.job = job
      this.watching = true
      this.$emit('changed')
      waitForFileServerJob(this.server.id, job && job.id, kind, since).then(done => {
        this.job = done
        if (done.state === 'Completed') {
          this.$message.success(this.$t('message.fileserver.directory.job.done'))
        } else {
          this.$message.error(this.$t('message.fileserver.directory.job.failed'))
        }
      }).catch(e => this.$notifyError(e)).finally(() => {
        this.watching = false
        this.$emit('changed')
      })
    }
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 12px; display: flex; gap: 8px; align-items: center; }
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.fix { color: #d46b08; margin-top: 2px; }
</style>
