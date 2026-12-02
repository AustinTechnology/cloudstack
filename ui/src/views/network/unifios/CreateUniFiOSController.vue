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
  <div class="wizard">
    <a-steps :current="step" size="small" style="margin-bottom: 20px">
      <a-step :title="$t('label.unifios.wizard.controller')" />
      <a-step :title="$t('label.unifios.wizard.owner')" />
      <a-step :title="$t('label.unifios.wizard.confirm')" />
      <a-step :title="$t('label.unifios.wizard.progress')" />
    </a-steps>

    <!-- Step 1: name, account, size, version -->
    <div v-show="step === 0">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.name')" required :validateStatus="nameStatus" :help="nameHelp">
          <a-input v-model:value="form.name" :maxlength="32" v-focus="true" @input="onNameInput" @blur="checkNow" />
        </a-form-item>

        <a-row v-if="canPickOwner" :gutter="16">
          <a-col :xs="24" :md="12">
            <a-form-item :label="$t('label.domain')" required>
              <a-select
                v-model:value="form.domainid"
                showSearch
                optionFilterProp="label"
                :loading="domainLoading"
                :options="domains.map(d => ({ value: d.id, label: d.path || d.name }))"
                @change="onDomain" />
            </a-form-item>
          </a-col>
          <a-col :xs="24" :md="12">
            <a-form-item :label="$t('label.account')" required>
              <a-select
                v-model:value="form.account"
                showSearch
                optionFilterProp="label"
                :loading="accountLoading"
                :options="accounts.map(a => ({ value: a.name, label: a.name }))" />
            </a-form-item>
          </a-col>
        </a-row>

        <a-alert v-if="canPickOwner && haloMapped === false" type="warning" showIcon :message="$t('message.unifios.halo.unmapped')" style="margin-bottom: 12px" />

        <a-form-item :label="$t('label.unifios.size')" required>
          <a-spin :spinning="offeringLoading">
            <a-radio-group v-model:value="form.offeringid" class="sizes">
              <a-radio v-for="o in offerings" :key="o.id" :value="o.id" class="size">
                <a-tooltip :title="o.id">
                  <strong>{{ o.displaytext || o.name }}</strong>
                </a-tooltip>
                <span class="detail">
                  {{ $t('label.unifios.ram') }} {{ formatMiB(o.ramlimit) }} ·
                  {{ $t('label.unifios.volume') }} {{ o.volumegb }} GiB
                </span>
                <span v-if="formatPrice(o.pricemonthlyex)" class="price">{{ $t('message.unifios.price', { price: formatPrice(o.pricemonthlyex) }) }}</span>
              </a-radio>
            </a-radio-group>
          </a-spin>
          <a-alert v-if="!offeringLoading && !offerings.length" type="warning" showIcon :message="$t('message.unifios.nosizes')" />
        </a-form-item>

        <a-form-item :label="$t('label.version')">
          <a-select v-model:value="form.version" :loading="releaseLoading" :options="releaseOptions" />
          <div class="hint">{{ $t('message.unifios.version.hint') }}</div>
        </a-form-item>
      </a-form>
      <a-alert type="warning" showIcon :message="$t('message.unifios.certificate')" />
    </div>

    <!-- Step 2: start choice, owner, backup -->
    <div v-show="step === 1">
      <a-form layout="vertical">
        <a-form-item :label="$t('label.unifios.start')">
          <a-radio-group v-model:value="form.start" @change="onStart">
            <a-radio value="new" class="choice">{{ $t('label.unifios.start.new') }}</a-radio>
            <a-radio value="unf" class="choice">{{ $t('label.unifios.start.unf') }}</a-radio>
            <a-radio value="unifi" class="choice">{{ $t('label.unifios.start.unifi') }}</a-radio>
          </a-radio-group>
        </a-form-item>

        <template v-if="form.start === 'unifi'">
          <a-checkbox v-model:checked="form.sso" @change="onStart">{{ $t('label.unifios.sso.question') }}</a-checkbox>
          <a-alert v-if="form.sso" type="error" showIcon :message="$t('message.unifios.sso.refused')" style="margin: 12px 0" />
          <a-alert v-else type="info" showIcon :message="$t('message.unifios.unifi.owner')" style="margin: 12px 0" />
        </template>

        <template v-if="needsOwner(form.start)">
          <a-row :gutter="16">
            <a-col :xs="24" :md="12">
              <a-form-item :label="$t('label.unifios.ownerusername')" required>
                <a-input v-model:value="form.ownerusername" :maxlength="64" autocomplete="off" />
              </a-form-item>
            </a-col>
            <a-col :xs="24" :md="12">
              <a-form-item :label="$t('label.unifios.consolename')">
                <a-input v-model:value="form.consolename" :maxlength="64" :placeholder="form.name" />
              </a-form-item>
            </a-col>
          </a-row>
          <a-row :gutter="16">
            <a-col :xs="24" :md="12">
              <a-form-item :label="$t('label.password')" required :validateStatus="passwordStatus" :help="passwordHelp">
                <a-input-password v-model:value="form.password" :maxlength="128" autocomplete="new-password" />
              </a-form-item>
            </a-col>
            <a-col :xs="24" :md="12">
              <a-form-item :label="$t('label.confirmpassword')" required>
                <a-input-password v-model:value="form.confirm" :maxlength="128" autocomplete="new-password" />
              </a-form-item>
            </a-col>
          </a-row>
          <div class="hint">{{ $t('message.unifios.owner.hint') }}</div>
        </template>
        <a-form-item v-else :label="$t('label.unifios.consolename')">
          <a-input v-model:value="form.consolename" :maxlength="64" :placeholder="form.name" />
        </a-form-item>

        <a-form-item v-if="form.start !== 'new' && !(form.start === 'unifi' && form.sso)" :label="$t('label.unifios.backupfile')" required>
          <input ref="file" type="file" :accept="form.start === 'unf' ? '.unf' : '.unifi'" :disabled="upload.busy" @change="onFile" />
          <div v-if="upload.name" class="upload">
            <div>{{ upload.name }} · {{ formatSize(upload.size) }}</div>
            <div v-if="upload.sha" class="hint">sha256 {{ upload.sha }}</div>
            <a-progress v-if="upload.busy || upload.done" :percent="upload.percent" :status="upload.done ? 'success' : 'active'" size="small" />
            <a-alert v-if="upload.error" type="error" showIcon :message="upload.error" />
            <a-alert v-if="upload.done" type="success" showIcon :message="$t('message.unifios.upload.complete')" />
          </div>
          <div class="hint">{{ $t('message.unifios.backup.hint.' + form.start) }}</div>
        </a-form-item>
      </a-form>
    </div>

    <!-- Step 3: confirm -->
    <div v-show="step === 2">
      <a-descriptions bordered size="small" :column="1">
        <a-descriptions-item :label="$t('label.name')">{{ hostname }}</a-descriptions-item>
        <a-descriptions-item v-if="canPickOwner" :label="$t('label.account')">{{ ownerLabel }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.unifios.size')">
          {{ selectedOffering ? (selectedOffering.displaytext || selectedOffering.name) : '' }}
          <span v-if="selectedOffering && formatPrice(selectedOffering.pricemonthlyex)"> · {{ $t('message.unifios.price', { price: formatPrice(selectedOffering.pricemonthlyex) }) }}</span>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('label.version')">{{ form.version }}</a-descriptions-item>
        <a-descriptions-item :label="$t('label.unifios.start')">{{ $t('label.unifios.start.' + form.start) }}</a-descriptions-item>
        <a-descriptions-item v-if="needsOwner(form.start)" :label="$t('label.unifios.ownerusername')">{{ form.ownerusername }}</a-descriptions-item>
        <a-descriptions-item v-if="upload.done" :label="$t('label.unifios.backupfile')">{{ upload.name }}</a-descriptions-item>
      </a-descriptions>
      <a-alert type="warning" showIcon :message="$t('message.unifios.certificate')" style="margin-top: 12px" />
      <a-alert v-if="createError" type="error" showIcon :message="createError" style="margin-top: 12px" />
    </div>

    <!-- Step 4: progress and next steps -->
    <div v-show="step === 3">
      <p>{{ $t('message.unifios.wizard.canclose') }}</p>
      <div v-if="created">
        <a-tooltip :title="created.id"><strong>{{ created.name }}</strong></a-tooltip>
        <a-tag :color="statusColour(current.status)" style="margin-left: 8px">{{ current.status }}</a-tag>
        <div v-if="current.statusdetail" class="hint">{{ current.statusdetail }}</div>
        <a-progress v-if="showRestore" :percent="current.restoreprogress" size="small" />
        <a-spin v-if="polling" size="small" />
        <a-alert v-if="current.status === 'Error'" type="error" showIcon :message="$t('message.unifios.wizard.error')" style="margin-top: 12px" />
        <next-steps v-if="current.status === 'Running'" :controller="current" :ownerusername="form.ownerusername" style="margin-top: 12px" />
      </div>
    </div>

    <div class="action-button">
      <a-button v-if="step === 0" @click="$emit('close-action')">{{ $t('label.cancel') }}</a-button>
      <a-button v-if="step > 0 && step < 3" :disabled="creating" @click="step--">{{ $t('label.previous') }}</a-button>
      <a-button v-if="step < 2" type="primary" :loading="checking" @click="next">{{ $t('label.next') }}</a-button>
      <a-button v-if="step === 2" type="primary" :loading="creating" @click="create">{{ $t('label.unifios.create') }}</a-button>
      <a-button v-if="step === 3" type="primary" @click="close">{{ $t('label.close') }}</a-button>
    </div>
  </div>
</template>

<script>
import { getAPI } from '@/api'
import store from '@/store'
import NextSteps from './NextSteps.vue'
import { asArray, checkName, createController, listController, listOfferings, listReleases, uploadChunk } from './unifiosApi'
import { backupKind, formatMiB, formatPrice, formatSize, needsOwner, sha256Hex, uploadInChunks, SETTLED_STATUSES } from './unifiosModel'

// Create wizard (DESIGN 7.3, review Q5/P5): name with a live check, account, size with its price, version, an optional backup upload
// in chunks, a confirmation, then the progress and next steps. createUniFiOSController is synchronous and POSTed, so the password
// is not in a URL, and it is dropped from the form as soon as the controller exists.
export default {
  name: 'CreateUniFiOSController',
  components: { NextSteps },
  props: { resource: { type: Object, default: () => ({}) } },
  inject: ['parentFetchData'],
  emits: ['close-action'],
  data () {
    return {
      step: 0,
      form: {
        name: '',
        domainid: store.getters.userInfo.domainid,
        account: store.getters.userInfo.account,
        offeringid: undefined,
        version: undefined,
        start: 'new',
        sso: false,
        ownerusername: '',
        password: '',
        confirm: '',
        consolename: ''
      },
      nameCheck: { state: 'idle', reason: '', hostname: '', name: '' },
      checking: false,
      domains: [],
      domainLoading: false,
      haloMapped: null,
      accounts: [],
      accountLoading: false,
      offerings: [],
      offeringLoading: false,
      releases: [],
      releaseLoading: false,
      upload: { busy: false, done: false, name: '', size: 0, sha: '', percent: 0, id: '', error: '' },
      creating: false,
      createError: '',
      created: null,
      current: {},
      polling: false
    }
  },
  computed: {
    canPickOwner () {
      return ['Admin', 'DomainAdmin'].includes(store.getters.userInfo.roletype)
    },
    selectedOffering () {
      return this.offerings.find(o => o.id === this.form.offeringid)
    },
    releaseOptions () {
      return this.releases.map(r => ({ value: r.version, label: r.version + (r.releasedate ? ' (' + r.releasedate + ')' : '') + (r.isdefault ? ' ' + this.$t('label.default') : '') }))
    },
    hostname () {
      return this.nameCheck.hostname || this.form.name
    },
    ownerLabel () {
      const d = this.domains.find(x => x.id === this.form.domainid)
      return (d ? (d.path || d.name) + ' / ' : '') + this.form.account
    },
    nameStatus () {
      if (this.nameCheck.state === 'checking') return 'validating'
      if (this.nameCheck.state === 'ok') return 'success'
      return this.nameCheck.state === 'bad' ? 'error' : ''
    },
    nameHelp () {
      if (this.nameCheck.state === 'ok') return this.$t('message.unifios.name.ok', { hostname: this.nameCheck.hostname })
      if (this.nameCheck.state === 'bad') return this.$t('message.unifios.name.' + this.nameCheck.reason)
      return this.$t('message.unifios.name.hint')
    },
    passwordStatus () {
      return this.form.password && this.form.password.length < 12 ? 'error' : ''
    },
    passwordHelp () {
      return this.passwordStatus ? this.$t('message.unifios.password.short') : ''
    },
    showRestore () {
      return this.current.setupmode && this.current.setupmode !== 'new' && this.current.status !== 'Running' && this.current.restoreprogress !== undefined && this.current.restoreprogress !== null
    }
  },
  created () {
    this.fetchOfferings()
    this.fetchReleases()
    if (this.canPickOwner) this.fetchDomains()
  },
  beforeUnmount () {
    this.gone = true
    clearTimeout(this.nameTimer)
  },
  methods: {
    formatMiB,
    formatPrice,
    formatSize,
    needsOwner,
    statusColour (s) {
      if (s === 'Running') return 'green'
      if (['Creating', 'Starting', 'Updating'].includes(s)) return 'blue'
      if (['Setup required', 'Degraded'].includes(s)) return 'orange'
      if (s === 'Error') return 'red'
      return 'default'
    },
    fetchOfferings () {
      this.offeringLoading = true
      listOfferings().then(l => {
        this.offerings = l
        if (l.length && !this.form.offeringid) this.form.offeringid = l[0].id
      }).catch(e => this.$notifyError(e)).finally(() => { this.offeringLoading = false })
    },
    fetchReleases () {
      this.releaseLoading = true
      listReleases().then(l => {
        this.releases = l.filter(r => r.allowed !== false)
        const def = this.releases.find(r => r.isdefault) || this.releases[0]
        if (def) this.form.version = def.version
      }).catch(e => this.$notifyError(e)).finally(() => { this.releaseLoading = false })
    },
    fetchDomains () {
      this.domainLoading = true
      getAPI('listDomains', { listall: true, details: 'min' }).then(json => {
        this.domains = asArray(json.listdomainsresponse.domain)
        this.fetchAccounts(this.form.domainid)
        this.fetchHaloMapping(this.form.domainid)
      }).finally(() => { this.domainLoading = false })
    },
    // Admin only. Uses the HaloPSA module's mapping list; when that module or API is absent nothing is shown.
    fetchHaloMapping (domainid) {
      this.haloMapped = null
      if (!domainid) return
      getAPI('listHaloCustomerMappings', { domainid, state: 'current' }).then(json => {
        const key = Object.keys(json).find(k => k.endsWith('response'))
        const body = key ? json[key] : {}
        const rows = Object.values(body).find(v => Array.isArray(v)) || []
        if (domainid === this.form.domainid) this.haloMapped = rows.length > 0
      }).catch(() => { this.haloMapped = null })
    },
    fetchAccounts (domainid) {
      this.accountLoading = true
      getAPI('listAccounts', { domainid, listall: true }).then(json => {
        this.accounts = asArray(json.listaccountsresponse.account)
        if (!this.accounts.some(a => a.name === this.form.account)) this.form.account = this.accounts.length ? this.accounts[0].name : undefined
      }).finally(() => { this.accountLoading = false })
    },
    onDomain (domainid) {
      this.form.account = undefined
      this.fetchAccounts(domainid)
      this.fetchHaloMapping(domainid)
    },
    // The live name check: 400 ms after the last keystroke, and straight away on blur.
    onNameInput () {
      this.form.name = (this.form.name || '').toLowerCase()
      this.nameCheck = { state: this.form.name ? 'checking' : 'idle', reason: '', hostname: '', name: this.form.name }
      clearTimeout(this.nameTimer)
      if (this.form.name) this.nameTimer = setTimeout(this.checkNow, 400)
    },
    async checkNow () {
      clearTimeout(this.nameTimer)
      const name = this.form.name
      if (!name || (this.nameCheck.name === name && ['ok', 'bad'].includes(this.nameCheck.state))) return
      this.nameCheck = { state: 'checking', reason: '', hostname: '', name }
      try {
        const r = await checkName(name)
        if (name !== this.form.name) return
        this.nameCheck = { state: r.available ? 'ok' : 'bad', reason: r.reason, hostname: r.hostname, name }
      } catch (e) {
        if (name === this.form.name) this.nameCheck = { state: 'idle', reason: '', hostname: '', name }
        this.$notifyError(e)
      }
    },
    async next () {
      if (this.step === 0) {
        this.checking = true
        await this.checkNow()
        this.checking = false
        if (this.nameCheck.state !== 'ok') return
        if (!this.form.offeringid) return this.$message.error(this.$t('message.unifios.nosizes'))
        if (this.canPickOwner && (!this.form.domainid || !this.form.account)) return this.$message.error(this.$t('label.required'))
        this.step = 1
      } else if (this.step === 1) {
        if (this.form.start === 'unifi' && this.form.sso) return
        if (needsOwner(this.form.start)) {
          if (!this.form.ownerusername) return this.$message.error(this.$t('label.unifios.ownerusername') + ': ' + this.$t('label.required'))
          if (!this.form.password || this.form.password.length < 12) return this.$message.error(this.$t('message.unifios.password.short'))
          if (this.form.password !== this.form.confirm) return this.$message.error(this.$t('message.unifios.password.mismatch'))
        }
        if (this.form.start !== 'new' && !this.upload.done) return this.$message.error(this.$t('message.unifios.upload.needed'))
        this.step = 2
      }
    },
    onStart () {
      this.upload = { busy: false, done: false, name: '', size: 0, sha: '', percent: 0, id: '', error: '' }
      if (this.$refs.file) this.$refs.file.value = ''
    },
    // The upload starts on selection (DESIGN 7.3): hash first, then the chunks in order.
    async onFile (ev) {
      const file = ev.target.files && ev.target.files[0]
      this.upload = { busy: false, done: false, name: '', size: 0, sha: '', percent: 0, id: '', error: '' }
      if (!file) return
      this.upload.name = file.name
      this.upload.size = file.size
      if (backupKind(file.name) !== this.form.start) {
        this.upload.error = this.$t('message.unifios.upload.kind.' + this.form.start)
        return
      }
      this.upload.busy = true
      try {
        const buffer = await file.arrayBuffer()
        this.upload.sha = await sha256Hex(buffer)
        const reply = await uploadInChunks(buffer, file.name, this.upload.sha, uploadChunk, (done, total) => {
          this.upload.percent = Math.floor(done * 100 / total)
        })
        this.upload.id = reply.uploadid
        this.upload.done = reply.state === 'complete'
        if (!this.upload.done) this.upload.error = this.$t('message.unifios.upload.incomplete')
      } catch (e) {
        this.upload.error = this.errorText(e)
      } finally {
        this.upload.busy = false
      }
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    async create () {
      const f = this.form
      const params = { name: f.name, offeringid: f.offeringid }
      if (f.version) params.version = f.version
      if (this.canPickOwner) {
        params.domainid = f.domainid
        params.account = f.account
      }
      if (needsOwner(f.start)) {
        params.ownerusername = f.ownerusername
        params.password = f.password
      }
      if (f.consolename) params.consolename = f.consolename
      if (f.start !== 'new') params.backupuploadid = this.upload.id
      this.creating = true
      this.createError = ''
      try {
        this.created = await createController(params)
        this.current = this.created
        f.password = ''
        f.confirm = ''
        this.step = 3
        this.parentFetchData()
        this.poll()
      } catch (e) {
        this.createError = this.errorText(e)
      } finally {
        this.creating = false
      }
    },
    // Every 5 s until the controller settles (DESIGN 7.3). The popup can be closed at any time; the Overview tab shows the same block.
    async poll () {
      this.polling = true
      try {
        while (!this.gone && this.created) {
          await new Promise(resolve => setTimeout(resolve, 5000))
          if (this.gone) break
          const c = await listController(this.created.id)
          if (c) this.current = c
          if (c && SETTLED_STATUSES.includes(c.status)) break
        }
      } catch (e) {
        // a failed poll only stops the live view; the list still shows the real status
      } finally {
        this.polling = false
        this.parentFetchData()
      }
    },
    close () {
      this.parentFetchData()
      this.$emit('close-action')
    }
  }
}
</script>

<style lang="scss" scoped>
.wizard {
  width: 80vw;
  @media (min-width: 900px) { width: 760px; }
}
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.sizes { display: flex; flex-direction: column; gap: 8px; }
.size { display: flex; align-items: baseline; }
.size .detail { color: rgba(0, 0, 0, 0.55); margin-left: 12px; }
.size .price { margin-left: 12px; font-weight: 500; }
.choice { display: block; margin-bottom: 6px; }
.upload { margin: 8px 0; }
.action-button { margin-top: 16px; text-align: right; button + button { margin-left: 8px; } }
</style>
