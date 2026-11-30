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
  <div class="voice-frame">
    <page-header v-if="!embedded" :title="$t('label.voice.order')" />

    <a-card :bordered="false" :style="embedded ? '' : 'margin-top: 12px'" :body-style="embedded ? { padding: 0 } : undefined">
      <a-steps :current="step" size="small" style="margin-bottom: 28px">
        <a-step :title="$t('label.voice.ordering.step.kind')" />
        <a-step :title="$t('label.voice.ordering.step.where')" />
        <a-step :title="$t('label.voice.ordering.step.quote')" />
        <a-step :title="$t('label.voice.ordering.step.confirm')" />
        <a-step :title="$t('label.voice.ordering.step.done')" />
      </a-steps>

      <!-- 0: what to order. Mobile numbers are not offered (Austin cannot provide them). -->
      <div v-if="step === 0">
        <h3>{{ $t('label.voice.ordering.kind.title') }}</h3>
        <a-radio-group v-model:value="kind" button-style="solid" size="large">
          <a-radio-button value="geographic">{{ $t('label.voice.ordering.kind.geographic') }}</a-radio-button>
          <a-radio-button value="1300">1300</a-radio-button>
          <a-radio-button value="1800">1800</a-radio-button>
        </a-radio-group>
        <p class="sub" style="margin-top: 12px">{{ kind === 'geographic' ? $t('label.voice.ordering.kind.geographic.help') : $t('label.voice.ordering.kind.special.help') }}</p>
      </div>

      <!-- 1: customer, and for a geographic number the suburb, emergency location and size -->
      <div v-if="step === 1">
        <h3>{{ $t('label.voice.ordering.where.title') }}</h3>
        <a-form layout="vertical" style="max-width: 640px">
          <a-form-item :label="$t('label.voice.ordering.customer')" required>
            <a-select
v-model:value="domainId"
show-search
option-filter-prop="label"
:loading="domainsLoading"
:options="domains.map(d => ({ value: d.id, label: d.path || d.name }))" />
          </a-form-item>
          <limit-notice v-if="domainId" :key="domainId" :resources="['dids']" :domainid="domainId" />
          <template v-if="kind === 'geographic'">
            <a-form-item :label="$t('label.voice.ordering.suburb')" required>
              <a-select
v-model:value="suburb"
show-search
:filter-option="false"
:not-found-content="suburbHint"
:options="suburbs.map(s => ({ value: s.value, label: s.value }))"
:placeholder="$t('label.voice.ordering.suburb.placeholder')"
@search="searchSuburbs" />
            </a-form-item>
            <a-form-item :label="$t('label.voice.ordering.location')" required :extra="$t('label.voice.ordering.location.help')">
              <a-select
v-model:value="locationId"
show-search
option-filter-prop="label"
:loading="locationsLoading"
:options="locations.map(l => ({ value: l.id, label: l.text + (l.missingfields ? ' (' + $t('label.voice.ordering.location.incomplete') + ')' : '') }))" />
            </a-form-item>
            <a-form-item :label="$t('label.voice.ordering.size')">
              <a-radio-group v-model:value="size" button-style="solid">
                <a-radio-button :value="1">{{ $t('label.voice.ordering.size.1') }}</a-radio-button>
                <a-radio-button :value="10">{{ $t('label.voice.ordering.size.10') }}</a-radio-button>
                <a-radio-button :value="100">{{ $t('label.voice.ordering.size.100') }}</a-radio-button>
              </a-radio-group>
            </a-form-item>
          </template>
        </a-form>
      </div>

      <!-- 2: the carrier's price. Free: nothing has been ordered yet. -->
      <div v-if="step === 2">
        <h3>{{ $t('label.voice.ordering.quote.title') }}</h3>
        <a-spin :spinning="busy">
          <template v-if="quote">
            <a-descriptions bordered size="small" :column="1" style="max-width: 720px" :label-style="{ width: '220px' }">
              <a-descriptions-item :label="$t('label.voice.ordering.customer')">{{ domainLabel }}</a-descriptions-item>
              <a-descriptions-item :label="$t('label.voice.ordering.what')">{{ whatText }}</a-descriptions-item>
              <a-descriptions-item v-if="quote.suburb" :label="$t('label.voice.ordering.suburb')">{{ quote.suburb }}</a-descriptions-item>
              <a-descriptions-item v-if="quote.locationname" :label="$t('label.voice.ordering.location')">{{ quote.locationname }}</a-descriptions-item>
              <a-descriptions-item :label="$t('label.voice.ordering.monthly')">${{ quote.pricepermonth }} <span class="sub">{{ $t('label.voice.ordering.gst') }}</span></a-descriptions-item>
              <a-descriptions-item v-if="quote.setupfee" :label="$t('label.voice.ordering.setup')">${{ quote.setupfee }} <span class="sub">{{ $t('label.voice.ordering.gst') }}</span></a-descriptions-item>
              <a-descriptions-item :label="$t('label.voice.ordering.expires')">{{ time(quote.quoteexpires) }}</a-descriptions-item>
            </a-descriptions>
            <a-alert type="info" show-icon style="max-width: 720px; margin-top: 12px" :message="$t('label.voice.ordering.quote.free')" />
          </template>
          <a-alert v-if="quoteError" type="error" show-icon :message="quoteError" style="max-width: 720px; margin-top: 12px" />
        </a-spin>
      </div>

      <!-- 3: typed confirmation, and where the numbers should ring. They arrive on a default route, so route them now. -->
      <div v-if="step === 3">
        <h3>{{ $t('label.voice.ordering.confirm.title') }}</h3>
        <a-alert type="warning" show-icon style="max-width: 720px; margin-bottom: 16px" :message="$t('label.voice.ordering.billable')" :description="$t('label.voice.ordering.billable.detail', { price: quote.pricepermonth, setup: quote.setupfee || '0.00' })" />
        <a-form layout="vertical" style="max-width: 560px">
          <a-form-item :label="$t('label.voice.ordering.route.title')" :extra="$t('label.voice.ordering.route.help')">
            <a-select v-model:value="routeType" :options="routeTypes" style="width: 100%" />
          </a-form-item>
          <a-form-item v-if="routeType !== 'none' && routeType !== 'voicemail'" :label="$t('label.voice.ordering.route.target.' + routeType)">
            <a-input v-model:value="routeTarget" />
          </a-form-item>
          <a-form-item :label="$t('label.voice.ordering.type.confirm', { word: confirmWord })" required>
            <a-input v-model:value="typed" :placeholder="confirmWord" />
          </a-form-item>
        </a-form>
      </div>

      <!-- 4: result of the order job -->
      <div v-if="step === 4">
        <a-spin :spinning="busy" :tip="$t('label.voice.ordering.working')">
          <a-result
v-if="result"
:status="resultStatus"
:title="$t('label.voice.ordering.state.' + result.state)"
:sub-title="result.numbers ? $t('label.voice.ordering.numbers') + ': ' + result.numbers : (result.message || '')">
            <template #extra>
              <a-button v-if="['sent', 'timedout'].includes(result.state)" type="primary" :loading="busy" @click="finish">{{ $t('label.voice.ordering.finish') }}</a-button>
              <a-button @click="toNumbers">{{ $t('label.voice.ordering.go.numbers') }}</a-button>
              <a-button @click="restart">{{ $t('label.voice.ordering.another') }}</a-button>
            </template>
          </a-result>
          <a-alert v-if="result && result.state === 'timedout'" type="warning" show-icon :message="$t('label.voice.ordering.timedout')" style="max-width: 720px; margin: 0 auto 12px" />
          <a-alert v-if="result && result.state === 'sent'" type="warning" show-icon :message="$t('label.voice.ordering.unrouted')" style="max-width: 720px; margin: 0 auto 12px" />
          <a-alert v-if="jobError" type="error" show-icon :message="jobError" style="max-width: 720px; margin: 0 auto 12px" />
        </a-spin>
      </div>

      <div v-if="step < 4" class="nav">
        <a-button v-if="step > 0" :disabled="busy" @click="back">{{ $t('label.voice.ordering.back') }}</a-button>
        <a-button v-if="step < 3" type="primary" :disabled="!canNext || busy" @click="next">{{ step === 1 ? $t('label.voice.ordering.get.quote') : $t('label.voice.ordering.next') }}</a-button>
        <a-button
v-else
type="primary"
danger
:disabled="typed !== confirmWord || busy"
:loading="busy"
@click="place">{{ $t('label.voice.ordering.place') }}</a-button>
      </div>
    </a-card>
  </div>
</template>

<script>
import { callAPI, postAPI } from '@/api'
import PageHeader from './components/PageHeader.vue'
import LimitNotice from './components/LimitNotice.vue'
import { dateTime } from './util'

const CONFIRM_WORD = 'ORDER'

// DESIGN 5.2 / 8.1: kind, where, quote (free), typed confirmation, route now. Admin only (the menu entry needs quoteVoiceNumbers, and the server refuses everyone else).
// Mobile numbers are not offered: there is no mobile option in this page and the server refuses the kind.
export default {
  name: 'VoiceOrder',
  components: { PageHeader, LimitNotice },
  // `embedded`: shown in a modal on Voice > Numbers (no page header; "Go to numbers" closes it). `ordered` carries the order once the carrier has it.
  props: { embedded: { type: Boolean, default: false } },
  emits: ['ordered', 'close'],
  data () {
    return {
      step: 0,
      kind: 'geographic',
      domains: [],
      domainsLoading: false,
      domainId: undefined,
      suburbs: [],
      suburb: undefined,
      suburbQuery: '',
      suburbTimer: null,
      locations: [],
      locationsLoading: false,
      locationId: undefined,
      size: 1,
      quote: null,
      quoteError: '',
      routeType: 'none',
      routeTarget: '',
      typed: '',
      busy: false,
      result: null,
      jobError: '',
      pollTimer: null
    }
  },
  computed: {
    confirmWord () { return CONFIRM_WORD },
    domainLabel () {
      const d = this.domains.find(x => x.id === this.domainId)
      return d ? (d.path || d.name) : ''
    },
    suburbHint () { return this.suburbQuery.length < 2 ? this.$t('label.voice.ordering.suburb.type') : this.$t('label.voice.ordering.suburb.none') },
    routeTypes () {
      return [
        { value: 'none', label: this.$t('label.voice.ordering.route.none') },
        { value: 'trunk', label: this.$t('label.voice.ordering.route.trunk') },
        { value: 'dialplan', label: this.$t('label.voice.ordering.route.dialplan') },
        { value: 'pstn', label: this.$t('label.voice.ordering.route.pstn') },
        { value: 'voicemail', label: this.$t('label.voice.ordering.route.voicemail') }
      ]
    },
    canNext () {
      if (this.step === 0) return !!this.kind
      if (this.step === 1) return !!this.domainId && (this.kind !== 'geographic' || (!!this.suburb && !!this.locationId))
      if (this.step === 2) return !!this.quote
      return true
    },
    whatText () {
      if (!this.quote) return ''
      return this.quote.kind === 'geographic' ? this.$t('label.voice.ordering.what.geographic', { n: this.quote.rangesize }) : this.$t('label.voice.ordering.what.special', { kind: this.quote.kind })
    },
    resultStatus () {
      if (!this.result) return 'info'
      return { completed: 'success', failed: 'error', timedout: 'warning', sent: 'warning', quoted: 'info' }[this.result.state] || 'info'
    }
  },
  created () {
    this.loadDomains()
    this.loadLocations()
  },
  beforeUnmount () {
    clearTimeout(this.suburbTimer)
    clearTimeout(this.pollTimer)
  },
  methods: {
    time: dateTime,
    loadDomains () {
      this.domainsLoading = true
      callAPI('listDomains', { listall: true, details: 'min' })
        .then(json => { this.domains = (json.listdomainsresponse && json.listdomainsresponse.domain) || [] })
        .catch(() => { this.domains = [] })
        .finally(() => { this.domainsLoading = false })
    },
    loadLocations () {
      this.locationsLoading = true
      callAPI('listVoiceOrderLocations', {})
        .then(json => { this.locations = (json.listvoiceorderlocationsresponse && json.listvoiceorderlocationsresponse.voiceorderlocation) || [] })
        .catch(e => { this.locations = []; this.$message.error(this.errorText(e)) })
        .finally(() => { this.locationsLoading = false })
    },
    searchSuburbs (q) {
      this.suburbQuery = q || ''
      clearTimeout(this.suburbTimer)
      if (this.suburbQuery.length < 2) { this.suburbs = []; return }
      this.suburbTimer = setTimeout(() => {
        callAPI('listVoiceSuburbs', { term: this.suburbQuery })
          .then(json => { this.suburbs = (json.listvoicesuburbsresponse && json.listvoicesuburbsresponse.voicesuburb) || [] })
          .catch(() => { this.suburbs = [] })
      }, 300)
    },
    errorText (e) {
      return (e && e.response && e.response.headers && e.response.headers['x-description']) || (e && e.message) || String(e)
    },
    next () {
      if (this.step === 1) {
        this.getQuote()
      } else {
        this.step++
      }
    },
    back () {
      if (this.step === 3) this.typed = ''
      this.step--
    },
    getQuote () {
      this.busy = true
      this.quote = null
      this.quoteError = ''
      this.step = 2
      const params = { kind: this.kind, domainid: this.domainId }
      if (this.kind === 'geographic') {
        params.suburb = this.suburb
        params.locationid = this.locationId
        params.rangesize = this.size
      }
      callAPI('quoteVoiceNumbers', params)
        .then(json => { this.quote = json.quotevoicenumbersresponse })
        .catch(e => { this.quoteError = this.errorText(e) })
        .finally(() => { this.busy = false })
    },
    routingJson () {
      const t = this.routeTarget.trim()
      const map = { trunk: 'TRUNK', dialplan: 'DIALPLAN', pstn: 'PSTN', voicemail: 'VOICEMAIL' }
      if (this.routeType === 'none' || (this.routeType !== 'voicemail' && !t)) return undefined
      return JSON.stringify([{ type: map[this.routeType], target: this.routeType === 'voicemail' ? '' : t }])
    },
    place () {
      this.runJob('orderVoiceNumbers', { quoteid: this.quote.id, confirmedprice: this.quote.pricepermonth, routing: this.routingJson() })
    },
    finish () {
      this.runJob('finishVoiceOrder', { orderid: this.result.id, routing: this.routingJson() })
    },
    // starts an async API and polls queryAsyncJobResult; the order's own state (sent, completed, timedout) is what the result page shows
    runJob (command, params) {
      this.step = 4
      this.busy = true
      this.jobError = ''
      postAPI(command, params).then(json => {
        const jobId = json[command.toLowerCase() + 'response'].jobid
        this.poll(jobId, command)
      }).catch(e => { this.busy = false; this.jobError = this.errorText(e); this.refreshResult() })
    },
    poll (jobId, command) {
      callAPI('queryAsyncJobResult', { jobid: jobId }).then(json => {
        const r = json.queryasyncjobresultresponse
        if (r.jobstatus === 0) {
          this.pollTimer = setTimeout(() => this.poll(jobId, command), 3000)
          return
        }
        this.busy = false
        if (r.jobstatus === 1) {
          this.result = (r.jobresult && (r.jobresult.voiceorder || r.jobresult)) || null
          if (this.result && ['sent', 'completed'].includes(this.result.state)) this.$emit('ordered', this.result)
        } else {
          this.jobError = (r.jobresult && r.jobresult.errortext) || this.$t('label.voice.ordering.job.failed')
          this.refreshResult()
        }
      }).catch(e => { this.busy = false; this.jobError = this.errorText(e) })
    },
    // after a failed job the order row may have moved on (failed, timedout, sent): show where it is
    refreshResult () {
      const id = (this.result && this.result.id) || (this.quote && this.quote.id)
      if (!id) return
      callAPI('listVoiceOrders', { id }).then(json => {
        const l = (json.listvoiceordersresponse && json.listvoiceordersresponse.voiceorder) || []
        if (l.length) this.result = l[0]
      }).catch(() => {})
    },
    toNumbers () {
      if (this.embedded) this.$emit('close', this.result)
      else this.$router.push('/voicenumbers')
    },
    restart () {
      this.step = 0
      this.quote = null
      this.result = null
      this.typed = ''
      this.jobError = ''
      this.suburb = undefined
      this.routeType = 'none'
      this.routeTarget = ''
    }
  }
}
</script>

<style scoped>
.nav { margin-top: 28px; display: flex; gap: 8px; }
.sub { color: rgba(0, 0, 0, 0.45); }
</style>
