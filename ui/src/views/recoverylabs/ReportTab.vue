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
    <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
      <a-popconfirm v-if="mayGenerate" :title="$t('message.recoverylabs.reports.generate.confirm')" :disabled="!reportable" @confirm="generate">
        <a-button type="primary" :disabled="!reportable" :loading="saving"><plus-outlined /> {{ $t('label.recoverylabs.reports.generate') }}</a-button>
      </a-popconfirm>
      <span v-if="mayGenerate && !reportable" style="color: #999">{{ $t('message.recoverylabs.reports.not.ready') }}</span>
      <a-button type="link" @click="load"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <report-table
      :reports="reports"
      :loading="loading"
      :admin="maySend"
      :showCustomer="false"
      @view="(r) => show(r, false)"
      @print="(r) => show(r, true)"
      @send="send" />
    <report-viewer :visible="viewing" :report="current" :autoPrint="autoPrint" @close="viewing = false" />
  </div>
</template>

<script>
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons-vue'
import { getAPI, postAPI } from '@/api'
import ReportTable from './reports/ReportTable.vue'
import ReportViewer from './reports/ReportViewer.vue'
import { canGenerate, canSend, errorText, reportList, runReportable } from './reports/util'

export default {
  name: 'RecoveryLabsReportTab',
  components: { ReportTable, ReportViewer, PlusOutlined, ReloadOutlined },
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return { reports: [], loading: false, saving: false, viewing: false, autoPrint: false, current: null, timer: null }
  },
  computed: {
    mayGenerate () {
      return canGenerate(this.$store.getters.apis)
    },
    maySend () {
      return canSend(this.$store.getters.apis)
    },
    reportable () {
      return runReportable(this.resource)
    }
  },
  watch: {
    'resource.id' () {
      this.load()
    }
  },
  created () {
    this.load()
    // The run report is written when the run finishes: look again every 15 s until it is there (DESIGN 12.2)
    this.timer = setInterval(() => {
      if (this.resource.phase !== 'DONE' || (this.reportable && this.reports.length === 0)) {
        this.load(true)
      }
    }, 15000)
  },
  beforeUnmount () {
    clearInterval(this.timer)
  },
  methods: {
    load (quiet) {
      this.loading = quiet !== true
      getAPI('listRecoveryLabReports', { runid: this.resource.id }).then(json => {
        this.reports = reportList(json)
      }).catch(e => this.$notifyError(e)).finally(() => { this.loading = false })
    },
    show (report, print) {
      this.current = report
      this.autoPrint = print
      this.viewing = true
    },
    generate () {
      this.saving = true
      postAPI('generateRecoveryLabReport', { runid: this.resource.id }).then(() => {
        this.$message.success(this.$t('message.recoverylabs.reports.generated'))
        this.load()
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.saving = false })
    },
    send (report) {
      postAPI('sendRecoveryLabReportToHalo', { id: report.id }).then(json => {
        const r = (json.sendrecoverylabreporttohaloresponse || {}).recoverylabreport || {}
        this.$message.success(r.halonotedetail || this.$t('message.recoverylabs.reports.halo.sent'))
        this.load()
      }).catch(e => this.$message.error(errorText(e)))
    }
  }
}
</script>
