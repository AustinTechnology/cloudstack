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
under the License.
-->
<template>
  <a-modal
    :visible="visible"
    :title="replace ? 'Replace address of ' + (replace.name || replace.carrierid) : 'New emergency location'"
    :width="820"
    :mask-closable="false"
    :footer="null"
    destroy-on-close
    @cancel="$emit('close')">
    <a-steps :current="step" size="small" style="margin-bottom: 16px">
      <a-step title="Find the address" />
      <a-step title="IPND details" />
    </a-steps>

    <!-- STEP 1: tenant, search (Site Connections LocIDs first, then Carbon), or a LocID typed by hand -->
    <div v-if="step === 0">
      <a-alert
        v-if="replace"
        type="info"
        show-icon
        style="margin-bottom: 12px"
        :message="'OTW cannot edit a location: a new location is created, its ' + (replace.numbercount || 0) + ' number(s) are moved to it and checked, then the old one is deleted.'" />
      <a-form layout="vertical">
        <a-form-item v-if="!replace" label="Tenant (owns the location)" required>
          <a-select
            v-model:value="domainid"
            show-search
            option-filter-prop="label"
            :options="domains"
            :loading="domainsLoading"
            placeholder="Select the customer's domain"
            @change="results = []; status = null" />
        </a-form-item>
        <a-form-item label="Address">
          <a-input-search
            v-model:value="query"
            placeholder="e.g. Level 2, 541 Hay St, Subiaco WA 6008"
            enter-button="Search"
            :loading="searching"
            :disabled="!domainid"
            @search="search" />
          <div class="sub" style="margin-top: 4px">Searches Carbon (Aussie Broadband) for the nbn LocID. Your search uses one call of a shared per-minute budget.</div>
        </a-form-item>
      </a-form>
      <a-alert v-if="status && status.message" :type="status.state === 'busy' ? 'warning' : 'info'" show-icon :message="status.message" style="margin-bottom: 12px" />
      <a-radio-group v-model:value="pick" style="width: 100%">
        <div v-for="(c, i) in results" :key="c.source + c.locid + i" class="cand">
          <a-radio :value="i">
            <strong>{{ c.formatted }}</strong>
            <a-tag style="margin-left: 8px">{{ c.locid }}</a-tag>
            <a-tag v-if="c.source === 'siteconnection'" color="blue">this customer's site connection</a-tag>
          </a-radio>
          <div v-if="c.ipndpreview" class="sub cand-sub">Sent to OTW as {{ c.ipndpreview }}</div>
        </div>
        <div class="cand">
          <a-radio value="manual">Enter a LocID by hand</a-radio>
          <div v-if="pick === 'manual'" class="cand-sub">
            <a-input v-model:value="locid" placeholder="LOC000123456789 (optional)" style="width: 260px; margin: 6px 0" />
            <a-alert v-if="locid && !locidOk" type="error" message="A LocID is LOC followed by 12 digits" show-icon style="margin-bottom: 6px" />
            <a-textarea v-model:value="address" :rows="2" placeholder="The address as free text; OTW validates it against the national address file" />
          </div>
        </div>
      </a-radio-group>
      <div class="foot">
        <a-button @click="$emit('close')">Cancel</a-button>
        <a-button type="primary" :disabled="!canNext" @click="next">Next</a-button>
      </div>
    </div>

    <!-- STEP 2: prefilled IPND fields, contact, name, optional numbers; OTW validation preview; create -->
    <div v-else>
      <a-descriptions bordered size="small" :column="1" :label-style="{ width: '200px' }" style="margin-bottom: 12px">
        <a-descriptions-item label="Address">{{ chosenAddress }}</a-descriptions-item>
        <a-descriptions-item label="LocID">{{ chosenLocId || 'none (manual address)' }}</a-descriptions-item>
        <a-descriptions-item v-if="chosen && chosen.ipndpreview" label="IPND fields">{{ chosen.ipndpreview }}</a-descriptions-item>
      </a-descriptions>
      <a-form layout="vertical">
        <a-form-item label="Location name (unique at OTW)" required>
          <a-input v-model:value="name" :maxlength="100" />
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="Contact: surname or organisation" required><a-input v-model:value="contactname" :maxlength="40" /></a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="Contact: given name"><a-input v-model:value="contactname2" :maxlength="40" /></a-form-item>
          </a-col>
        </a-row>
        <a-form-item label="Contact number (IPND requires one for VoIP services)" required>
          <a-input v-model:value="contactphone" placeholder="08 9123 4567" style="width: 260px" />
        </a-form-item>
        <a-form-item v-if="!replace" label="Move these numbers to the new location (optional)">
          <a-select v-model:value="numbers" mode="multiple" :options="numberOptions" placeholder="Numbers of this tenant" option-filter-prop="label" />
        </a-form-item>
      </a-form>
      <a-alert v-if="otwMessage" :type="otwType" show-icon :message="otwMessage" style="margin-bottom: 12px; white-space: pre-line" />
      <div class="foot">
        <a-button @click="step = 0">Back</a-button>
        <a-button :loading="busy === 'validate'" :disabled="!canCreate || !!busy" @click="validate">Check with OTW</a-button>
        <a-button type="primary" :loading="busy === 'create'" :disabled="!canCreate || !!busy" @click="create">{{ replace ? 'Replace' : 'Create' }}</a-button>
      </div>
    </div>
  </a-modal>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import { LOCID, defaultName, requestOf, splitSearch } from '../ipnd'
import { listOf } from '../util'

const rootOf = (json, cmd) => (json && json[cmd.toLowerCase() + 'response']) || {}

// The create / replace wizard (DESIGN 21.5): search -> pick a LocID -> prefilled IPND fields -> OTW validation preview -> create. In dry-run mode
// the server answers with the exact fields OTW would receive and nothing is sent.
export default {
  name: 'VoiceIpndWizard',
  props: {
    visible: { type: Boolean, default: false },
    replace: { type: Object, default: null },
    domains: { type: Array, default: () => [] },
    domainsLoading: { type: Boolean, default: false },
    numbersAll: { type: Array, default: () => [] }
  },
  emits: ['close', 'done'],
  data () {
    return {
      step: 0,
      domainid: undefined,
      query: '',
      searching: false,
      results: [],
      status: null,
      pick: undefined,
      locid: '',
      address: '',
      name: '',
      contactname: '',
      contactname2: '',
      contactphone: '',
      numbers: [],
      busy: '',
      otwMessage: '',
      otwType: 'info'
    }
  },
  computed: {
    locidOk () { return !this.locid || LOCID.test(this.locid.trim().toUpperCase()) },
    chosen () { return typeof this.pick === 'number' ? this.results[this.pick] : null },
    chosenAddress () { return this.chosen ? this.chosen.formatted : this.address },
    chosenLocId () { return this.chosen ? this.chosen.locid : (this.locid || '').trim().toUpperCase() },
    canNext () {
      if (!this.domainid) return false
      if (this.pick === 'manual') return this.locidOk && !!this.address.trim()
      return !!this.chosen
    },
    canCreate () { return !!(this.name.trim() && this.contactname.trim() && this.contactphone.trim()) },
    tenantName () { return ((this.domains.find(d => d.value === this.domainid) || {}).label || '').split('/').pop() },
    numberOptions () {
      return this.numbersAll.filter(n => n.domainid === this.domainid).map(n => ({ value: n.number, label: n.number + (n.alias ? ' — ' + n.alias : '') + (n.ipndname ? ' (now: ' + n.ipndname + ')' : '') }))
    }
  },
  watch: {
    visible (v) {
      if (!v) return
      Object.assign(this.$data, this.$options.data.call(this))
      if (this.replace) {
        this.domainid = this.replace.domainid
        this.query = this.replace.address || ''
        this.name = this.replace.name || ''
        this.contactname = this.replace.contactname || ''
      }
    }
  },
  methods: {
    errorText (e) { return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e) },
    async search () {
      this.searching = true
      this.pick = undefined
      try {
        const json = await callAPI('searchVoiceEmergencyAddress', { query: this.query, domainid: this.domainid })
        const { candidates, status } = splitSearch(listOf(json, 'searchVoiceEmergencyAddress', 'voiceemergencyaddress'))
        this.results = candidates
        this.status = status
        if (candidates.length) this.pick = 0
      } catch (e) {
        this.results = []
        this.status = { state: 'manual', message: this.errorText(e) }
      } finally {
        this.searching = false
      }
    },
    next () {
      if (!this.replace || !this.name) this.name = defaultName(this.tenantName, this.chosen)
      this.otwMessage = ''
      this.step = 1
    },
    params () {
      const p = requestOf({
        manual: this.pick === 'manual',
        candidate: this.chosen,
        locid: this.locid,
        address: this.address,
        name: this.name,
        contactname: this.contactname,
        contactname2: this.contactname2,
        contactphone: this.contactphone
      })
      if (!this.replace) {
        p.domainid = this.domainid
        if (this.numbers.length) p.numbers = this.numbers.join(',')
      }
      return p
    },
    async validate () {
      this.busy = 'validate'
      try {
        const cmd = 'createVoiceEmergencyLocation'
        const json = await postAPI(cmd, { ...this.params(), domainid: this.domainid, validateonly: true })
        const obj = rootOf(json, cmd).voiceemergencylocation || {}
        this.otwType = obj.dryrun ? 'warning' : 'info'
        this.otwMessage = obj.message || 'OTW accepted the address.'
      } catch (e) {
        this.otwType = 'error'
        this.otwMessage = this.errorText(e)
      } finally {
        this.busy = ''
      }
    },
    async create () {
      this.busy = 'create'
      try {
        const cmd = this.replace ? 'replaceVoiceEmergencyLocation' : 'createVoiceEmergencyLocation'
        const p = this.params()
        if (this.replace) p.id = this.replace.id
        const json = await postAPI(cmd, p)
        const obj = rootOf(json, cmd).voiceemergencylocation || {}
        if (obj.dryrun) {
          this.otwType = 'warning'
          this.otwMessage = obj.message
          return
        }
        this.$emit('done', obj)
      } catch (e) {
        this.otwType = 'error'
        this.otwMessage = this.errorText(e)
      } finally {
        this.busy = ''
      }
    }
  }
}
</script>

<style scoped>
.sub { color: rgba(0, 0, 0, 0.45); }
.cand { padding: 6px 0; border-bottom: 1px solid #f0f0f0; }
.cand-sub { margin-left: 24px; }
.foot { display: flex; justify-content: flex-end; gap: 8px; margin-top: 16px; }
</style>
