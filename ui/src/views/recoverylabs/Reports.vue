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
  <a-card :bordered="false">
    <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
      <a-select v-model:value="kind" style="width: 180px" :options="kinds" @change="load" />
      <a-button v-if="mayGenerate" type="primary" @click="openGenerate"><plus-outlined /> {{ $t('label.recoverylabs.reports.generate') }}</a-button>
      <a-button type="link" @click="load"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <report-table
      :reports="reports"
      :loading="loading"
      :admin="maySend"
      @view="(r) => show(r, false)"
      @print="(r) => show(r, true)"
      @send="send" />

    <report-viewer :visible="viewing" :report="current" :autoPrint="autoPrint" @close="viewing = false" />

    <a-modal
      :visible="generateVisible"
      :title="$t('label.recoverylabs.reports.generate')"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: !request }"
      @ok="generate"
      @cancel="generateVisible = false">
      <a-form layout="vertical">
        <a-form-item>
          <a-radio-group v-model:value="form.kind">
            <a-radio-button value="run">{{ $t('label.recoverylabs.reports.kind.run') }}</a-radio-button>
            <a-radio-button value="monthly">{{ $t('label.recoverylabs.reports.kind.monthly') }}</a-radio-button>
          </a-radio-group>
        </a-form-item>
        <a-form-item v-if="form.kind === 'run'" :label="$t('label.recoverylabs.reports.run.select')" :help="$t('message.recoverylabs.reports.not.ready')">
          <a-select v-model:value="form.runid" show-search option-filter-prop="label" :options="runOptions" :loading="loadingRuns" />
        </a-form-item>
        <template v-else>
          <a-form-item :label="$t('label.recoverylabs.reports.domain.select')">
            <a-select v-model:value="form.domainid" show-search option-filter-prop="label" :options="domainOptions" :loading="loadingDomains" />
          </a-form-item>
          <a-form-item
            :label="$t('label.recoverylabs.reports.period')"
            :validate-status="periodBad ? 'error' : ''"
            :help="$t('message.recoverylabs.reports.period.help')">
            <a-input v-model:value="form.period" placeholder="2026-11" />
          </a-form-item>
        </template>
      </a-form>
    </a-modal>
  </a-card>
</template>

<script>
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons-vue'
import { getAPI, postAPI } from '@/api'
import ReportTable from './reports/ReportTable.vue'
import ReportViewer from './reports/ReportViewer.vue'
import { canGenerate, canSend, errorText, generateRequest, periodError, previousMonth, reportList, runReportable } from './reports/util'

export default {
  name: 'RecoveryLabsReports',
  components: { ReportTable, ReportViewer, PlusOutlined, ReloadOutlined },
  data () {
    return {
      kind: '',
      reports: [],
      loading: false,
      viewing: false,
      autoPrint: false,
      current: null,
      generateVisible: false,
      saving: false,
      form: { kind: 'run', runid: undefined, domainid: undefined, period: previousMonth() },
      runs: [],
      domains: [],
      loadingRuns: false,
      loadingDomains: false
    }
  },
  computed: {
    mayGenerate () {
      return canGenerate(this.$store.getters.apis)
    },
    maySend () {
      return canSend(this.$store.getters.apis)
    },
    kinds () {
      return [
        { value: '', label: this.$t('label.all') },
        { value: 'run', label: this.$t('label.recoverylabs.reports.kind.run') },
        { value: 'monthly', label: this.$t('label.recoverylabs.reports.kind.monthly') }
      ]
    },
    request () {
      return generateRequest(this.form)
    },
    periodBad () {
      return this.form.kind === 'monthly' && !!periodError(this.form.period)
    },
    runOptions () {
      return this.runs.filter(runReportable).map(r => ({ value: r.id, label: r.verificationjobname + ' · ' + (r.domain || '') + ' · ' + (r.ended ? this.$toLocaleDate(r.ended) : '') }))
    },
    domainOptions () {
      return this.domains.map(d => ({ value: d.id, label: d.path || d.name }))
    }
  },
  created () {
    this.load()
  },
  methods: {
    load () {
      this.loading = true
      getAPI('listRecoveryLabReports', this.kind ? { kind: this.kind } : {}).then(json => {
        this.reports = reportList(json)
      }).catch(e => { this.reports = []; this.$message.error(errorText(e)) }).finally(() => { this.loading = false })
    },
    show (report, print) {
      this.current = report
      this.autoPrint = print
      this.viewing = true
    },
    send (report) {
      postAPI('sendRecoveryLabReportToHalo', { id: report.id }).then(json => {
        const r = (json.sendrecoverylabreporttohaloresponse || {}).recoverylabreport || {}
        this.$message.success(r.halonotedetail || this.$t('message.recoverylabs.reports.halo.sent'))
        this.load()
      }).catch(e => this.$message.error(errorText(e)))
    },
    openGenerate () {
      this.form = { kind: 'run', runid: undefined, domainid: undefined, period: previousMonth() }
      this.generateVisible = true
      this.loadingRuns = true
      getAPI('listRecoveryLabRuns', {}).then(json => {
        this.runs = (json.listrecoverylabrunsresponse || {}).recoverylabrun || []
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.loadingRuns = false })
      if (!this.domains.length) {
        this.loadingDomains = true
        getAPI('listDomains', { listall: true, details: 'min' }).then(json => {
          this.domains = (json.listdomainsresponse || {}).domain || []
        }).catch(e => this.$message.error(errorText(e))).finally(() => { this.loadingDomains = false })
      }
    },
    generate () {
      if (!this.request) {
        return
      }
      this.saving = true
      postAPI('generateRecoveryLabReport', this.request).then(() => {
        this.$message.success(this.$t('message.recoverylabs.reports.generated'))
        this.generateVisible = false
        this.load()
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.saving = false })
    }
  }
}
</script>
