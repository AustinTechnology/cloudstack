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
    <a-tabs v-model:activeKey="tab">
      <!-- VLANs: the plugin's lab pool (DESIGN 6.1) -->
      <a-tab-pane key="vlans" :tab="$t('label.recoverylabs.sandbox.vlans')">
        <a-alert
          v-if="summary.quarantined > 0"
          type="error"
          show-icon
          style="margin-bottom: 12px"
          :message="$t('message.recoverylabs.sandbox.quarantined', { count: summary.quarantined })">
          <template #description>
            <router-link to="/recoverylaborphan">{{ $t('label.recoverylabs.orphans') }}</router-link>
          </template>
        </a-alert>
        <a-alert
          v-else-if="!loadingVlans && summary.total === 0"
          type="warning"
          show-icon
          style="margin-bottom: 12px"
          :message="$t('message.recoverylabs.sandbox.empty')" />
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center">
          <a-button type="primary" @click="openAdd"><plus-outlined /> {{ $t('label.recoverylabs.sandbox.vlans.add') }}</a-button>
          <a-popconfirm
            :title="$t('message.recoverylabs.sandbox.vlans.remove', { vlans: removeSpec })"
            :disabled="selected.length === 0"
            @confirm="removeSelected">
            <a-button :disabled="selected.length === 0"><delete-outlined /> {{ $t('label.recoverylabs.sandbox.vlans.remove') }}</a-button>
          </a-popconfirm>
          <a-button type="link" @click="loadVlans"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
          <span style="margin-left: auto">
            <a-tag color="green">{{ summary.free }} {{ $t('label.recoverylabs.sandbox.free') }}</a-tag>
            <a-tag color="blue">{{ summary.leased }} {{ $t('label.recoverylabs.sandbox.leased') }}</a-tag>
            <a-tag color="red">{{ summary.quarantined }} {{ $t('label.recoverylabs.sandbox.quarantined') }}</a-tag>
          </span>
        </div>
        <a-table
          size="small"
          :loading="loadingVlans"
          :columns="vlanColumns"
          :dataSource="vlans"
          :rowKey="(v) => v.id"
          :rowSelection="{ selectedRowKeys: selected, onChange: onSelect, getCheckboxProps: (v) => ({ disabled: v.state !== 'free' }) }"
          :pagination="{ defaultPageSize: 20 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'state'">
              <a-tooltip :title="record.id">
                <a-tag :color="stateColor(record.state)">{{ record.state }}</a-tag>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'runid'">
              <span v-if="record.runid">{{ record.verificationjobname }} <span style="color: #999">({{ record.runid.substring(0, 8) }})</span></span>
            </template>
            <template v-else-if="column.dataIndex === 'since'">
              {{ sinceOf(record) ? $toLocaleDate(sinceOf(record)) : '' }}
            </template>
          </template>
        </a-table>
      </a-tab-pane>

      <!-- Scripts: versioned, admin-authored (DESIGN 6.3) -->
      <a-tab-pane key="scripts" :tab="$t('label.recoverylabs.sandbox.scripts')">
        <div style="margin-bottom: 12px; display: flex; gap: 8px">
          <a-button type="primary" @click="openScript(null)"><plus-outlined /> {{ $t('label.recoverylabs.sandbox.script.create') }}</a-button>
          <a-button type="link" @click="loadScripts"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
        </div>
        <a-table
          size="small"
          :loading="loadingScripts"
          :columns="scriptColumns"
          :dataSource="scripts"
          :rowKey="(s) => s.id"
          :expandedRowKeys="expanded"
          :pagination="{ defaultPageSize: 20 }"
          @expand="onExpand">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'version'"><a-tag>v{{ record.version }}</a-tag></template>
            <template v-else-if="column.dataIndex === 'created'">{{ record.created ? $toLocaleDate(record.created) : '' }}</template>
            <template v-else-if="column.key === 'actions'">
              <a-button size="small" type="link" @click.stop="openScript(record)"><edit-outlined /> {{ $t('label.edit') }}</a-button>
              <a-popconfirm :title="$t('message.recoverylabs.sandbox.script.delete', { name: record.name })" @confirm="removeScript(record)">
                <a-button size="small" type="link" danger @click.stop><delete-outlined /> {{ $t('label.delete') }}</a-button>
              </a-popconfirm>
            </template>
          </template>
          <template #expandedRowRender="{ record }">
            <a-table
              size="small"
              :loading="!versions[record.name]"
              :columns="versionColumns"
              :dataSource="versions[record.name] || []"
              :rowKey="(s) => s.id"
              :pagination="false">
              <template #bodyCell="{ column, record: v }">
                <template v-if="column.dataIndex === 'version'"><a-tag>v{{ v.version }}</a-tag></template>
                <template v-else-if="column.dataIndex === 'created'">{{ v.created ? $toLocaleDate(v.created) : '' }}</template>
                <template v-else-if="column.dataIndex === 'body'"><pre class="body">{{ v.body }}</pre></template>
              </template>
            </a-table>
          </template>
        </a-table>
      </a-tab-pane>
    </a-tabs>

    <!-- Add VLANs -->
    <a-modal
      :visible="addVisible"
      :title="$t('label.recoverylabs.sandbox.vlans.add')"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: !!addCheck.error }"
      @ok="addVlans"
      @cancel="addVisible = false">
      <a-form layout="vertical">
        <a-form-item
          :label="$t('label.recoverylabs.sandbox.vlans')"
          :validate-status="addSpec && addCheck.error ? 'error' : ''"
          :help="addSpec && addCheck.error ? addCheck.error : $t('message.recoverylabs.sandbox.vlans.help')">
          <a-input v-model:value="addSpec" placeholder="1101-1108" @pressEnter="addVlans" />
        </a-form-item>
        <span v-if="!addCheck.error">{{ $t('message.recoverylabs.sandbox.vlans.count', { count: addCheck.ids.length }) }}</span>
      </a-form>
    </a-modal>

    <!-- New script, or the next version of one -->
    <a-modal
      :visible="scriptVisible"
      :title="form.id ? $t('label.recoverylabs.sandbox.script.update', { name: form.name, version: form.version + 1 }) : $t('label.recoverylabs.sandbox.script.create')"
      :width="760"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: !!scriptCheck }"
      @ok="saveScript"
      @cancel="scriptVisible = false">
      <a-form layout="vertical">
        <a-form-item v-if="!form.id" :label="$t('label.name')" required>
          <a-input v-model:value="form.name" />
        </a-form-item>
        <a-form-item :label="$t('label.description')">
          <a-input v-model:value="form.description" />
        </a-form-item>
        <div style="display: flex; gap: 16px">
          <a-form-item :label="$t('label.recoverylabs.sandbox.script.interpreter')">
            <a-select v-model:value="form.interpreter" style="width: 200px" :options="interpreters" />
          </a-form-item>
          <a-form-item :label="$t('label.recoverylabs.sandbox.script.timeout')">
            <a-input-number v-model:value="form.timeoutsec" :min="1" :max="300" />
          </a-form-item>
        </div>
        <a-form-item
          :label="$t('label.recoverylabs.sandbox.script.body')"
          :validate-status="scriptCheck && form.body ? 'error' : ''"
          :help="(scriptCheck && form.body ? scriptCheck + '. ' : '') + sizeText">
          <a-textarea v-model:value="form.body" :rows="14" style="font-family: monospace" spellcheck="false" />
        </a-form-item>
        <a-alert type="info" show-icon :message="$t('message.recoverylabs.sandbox.script.help')" />
      </a-form>
    </a-modal>
  </a-card>
</template>

<script>
import { getAPI, postAPI } from '@/api'
import { byteLength, errorText, parseVlanSpec, poolSummary, removable, scriptProblem, scriptRequest, SCRIPT_MAX_BYTES, sinceOf, specOf, stateColor } from './sandbox/util'

const BLANK = { id: '', name: '', description: '', interpreter: 'sh', timeoutsec: 300, body: '', version: 0 }

export default {
  name: 'RecoveryLabsSandbox',
  data () {
    return {
      tab: 'vlans',
      vlans: [],
      selected: [],
      loadingVlans: false,
      scripts: [],
      versions: {},
      expanded: [],
      loadingScripts: false,
      saving: false,
      addVisible: false,
      addSpec: '',
      scriptVisible: false,
      form: { ...BLANK },
      interpreters: [{ value: 'sh', label: 'sh (verifier or Linux guest)' }, { value: 'powershell', label: 'PowerShell (Windows guest)' }],
      vlanColumns: [
        { title: this.$t('label.recoverylabs.sandbox.vlan'), dataIndex: 'vlan', width: 100, sorter: (a, b) => a.vlan - b.vlan, defaultSortOrder: 'ascend' },
        { title: this.$t('label.state'), dataIndex: 'state', width: 140 },
        { title: this.$t('label.recoverylabs.runs'), dataIndex: 'runid' },
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.recoverylabs.sandbox.since'), dataIndex: 'since', width: 190 },
        { title: this.$t('label.reason'), dataIndex: 'reason' }
      ],
      scriptColumns: [
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.recoverylabs.sandbox.version'), dataIndex: 'version', width: 90 },
        { title: this.$t('label.recoverylabs.sandbox.script.interpreter'), dataIndex: 'interpreter', width: 120 },
        { title: this.$t('label.recoverylabs.sandbox.script.timeout'), dataIndex: 'timeoutsec', width: 120 },
        { title: this.$t('label.description'), dataIndex: 'description' },
        { title: this.$t('label.created'), dataIndex: 'created', width: 190 },
        { title: '', key: 'actions', width: 170 }
      ],
      versionColumns: [
        { title: this.$t('label.recoverylabs.sandbox.version'), dataIndex: 'version', width: 90 },
        { title: this.$t('label.created'), dataIndex: 'created', width: 190 },
        { title: this.$t('label.recoverylabs.sandbox.script.body'), dataIndex: 'body' }
      ]
    }
  },
  computed: {
    summary () {
      return poolSummary(this.vlans)
    },
    addCheck () {
      return parseVlanSpec(this.addSpec)
    },
    removeSpec () {
      return specOf(this.selected.map(id => (this.vlans.find(v => v.id === id) || {}).vlan).filter(v => v !== undefined))
    },
    scriptCheck () {
      return scriptProblem({ name: this.form.name, body: this.form.body, timeoutsec: this.form.timeoutsec, isNew: !this.form.id })
    },
    sizeText () {
      return `${byteLength(this.form.body)} / ${SCRIPT_MAX_BYTES} bytes`
    }
  },
  created () {
    this.loadVlans()
    this.loadScripts()
  },
  methods: {
    stateColor,
    sinceOf,
    loadVlans () {
      this.loadingVlans = true
      getAPI('listRecoveryLabVlans', {}).then(json => {
        this.vlans = json.listrecoverylabvlansresponse.recoverylabvlan || []
        const ids = removable(this.vlans).map(v => v.id)
        this.selected = this.selected.filter(id => ids.includes(id))
      }).catch(e => { this.vlans = []; this.$message.error(errorText(e)) }).finally(() => { this.loadingVlans = false })
    },
    onSelect (keys) {
      this.selected = keys
    },
    openAdd () {
      this.addSpec = ''
      this.addVisible = true
    },
    addVlans () {
      if (this.addCheck.error) {
        return
      }
      this.saving = true
      postAPI('addRecoveryLabVlans', { vlans: specOf(this.addCheck.ids) }).then(() => {
        this.$message.success(this.$t('message.recoverylabs.sandbox.vlans.added', { count: this.addCheck.ids.length }))
        this.addVisible = false
        this.loadVlans()
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.saving = false })
    },
    removeSelected () {
      const spec = this.removeSpec
      postAPI('removeRecoveryLabVlans', { vlans: spec }).then(() => {
        this.$message.success(this.$t('message.recoverylabs.sandbox.vlans.removed', { vlans: spec }))
        this.selected = []
        this.loadVlans()
      }).catch(e => { this.$message.error(errorText(e)); this.loadVlans() })
    },
    loadScripts () {
      this.loadingScripts = true
      getAPI('listRecoveryLabScripts', {}).then(json => {
        this.scripts = json.listrecoverylabscriptsresponse.recoverylabscript || []
        this.versions = {}
        this.expanded = []
      }).catch(e => { this.scripts = []; this.$message.error(errorText(e)) }).finally(() => { this.loadingScripts = false })
    },
    onExpand (open, record) {
      this.expanded = open ? [...this.expanded, record.id] : this.expanded.filter(k => k !== record.id)
      if (open && !this.versions[record.name]) {
        getAPI('listRecoveryLabScripts', { name: record.name, versions: true }).then(json => {
          this.versions = { ...this.versions, [record.name]: json.listrecoverylabscriptsresponse.recoverylabscript || [] }
        }).catch(e => this.$message.error(errorText(e)))
      }
    },
    openScript (record) {
      this.form = record
        ? { id: record.id, name: record.name, description: record.description || '', interpreter: record.interpreter, timeoutsec: record.timeoutsec, body: record.body || '', version: record.version }
        : { ...BLANK }
      this.scriptVisible = true
    },
    saveScript () {
      if (this.scriptCheck) {
        return
      }
      const isNew = !this.form.id
      this.saving = true
      postAPI(isNew ? 'createRecoveryLabScript' : 'updateRecoveryLabScript', scriptRequest(this.form, isNew)).then(json => {
        this.$message.success(this.$t(isNew ? 'message.recoverylabs.sandbox.script.created' : 'message.recoverylabs.sandbox.script.updated', { name: this.form.name }))
        this.scriptVisible = false
        this.loadScripts()
      }).catch(e => this.$message.error(errorText(e))).finally(() => { this.saving = false })
    },
    removeScript (record) {
      postAPI('deleteRecoveryLabScript', { id: record.id }).then(() => {
        this.$message.success(this.$t('message.recoverylabs.sandbox.script.deleted', { name: record.name }))
        this.loadScripts()
      }).catch(e => this.$message.error(errorText(e)))
    }
  }
}
</script>

<style scoped>
.body {
  margin: 0;
  max-height: 260px;
  overflow: auto;
  white-space: pre-wrap;
  font-size: 12px;
}
</style>
