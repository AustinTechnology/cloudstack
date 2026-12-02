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
  <a-modal
    :visible="visible"
    :title="report ? report.name : ''"
    :width="980"
    :footer="null"
    @cancel="$emit('close')">
    <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
      <a-button type="primary" :disabled="!html" @click="print"><printer-outlined /> {{ $t('label.recoverylabs.reports.print') }}</a-button>
      <a-button :disabled="!html" @click="save"><download-outlined /> {{ $t('label.recoverylabs.reports.download') }}</a-button>
      <span v-if="meta" style="margin-left: auto; color: #999; font-size: 12px">SHA-256 {{ meta.sha256 }}</span>
    </div>
    <a-spin :spinning="loading">
      <!-- No script runs in the report: the sandbox leaves out allow-scripts and the page is the server's escaped HTML. -->
      <iframe
        ref="frame"
        title="report"
        sandbox="allow-same-origin"
        :srcdoc="html"
        style="width: 100%; height: 70vh; border: 1px solid #d9d9d9; background: #fff" />
    </a-spin>
  </a-modal>
</template>

<script>
import { PrinterOutlined } from '@ant-design/icons-vue'
import { getAPI } from '@/api'
import { downloadOf, errorText, safeName } from './util'

export default {
  name: 'RecoveryLabsReportViewer',
  components: { PrinterOutlined },
  props: {
    visible: { type: Boolean, default: false },
    report: { type: Object, default: null },
    autoPrint: { type: Boolean, default: false }
  },
  emits: ['close'],
  data () {
    return { html: '', meta: null, loading: false }
  },
  watch: {
    visible (v) {
      if (v) {
        this.load()
      } else {
        this.html = ''
        this.meta = null
      }
    }
  },
  methods: {
    load () {
      if (!this.report) {
        return
      }
      this.loading = true
      getAPI('downloadRecoveryLabReport', { id: this.report.id }).then(json => {
        this.meta = downloadOf(json)
        this.html = this.meta ? this.meta.content : ''
        if (this.autoPrint) {
          // give the frame a moment to lay the page out before the print dialog
          setTimeout(this.print, 400)
        }
      }).catch(e => {
        this.$message.error(errorText(e))
        this.$emit('close')
      }).finally(() => { this.loading = false })
    },
    print () {
      const frame = this.$refs.frame
      if (frame && frame.contentWindow) {
        frame.contentWindow.focus()
        frame.contentWindow.print()
      }
    },
    save () {
      const blob = new Blob([this.html], { type: 'text/html;charset=utf-8' })
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = safeName(this.meta && this.meta.name)
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
      setTimeout(() => URL.revokeObjectURL(a.href), 1000)
    }
  }
}
</script>
