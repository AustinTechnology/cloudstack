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
  <div>
    <a-alert v-if="readOnly && readOnlyReason" type="warning" show-icon :message="readOnlyReason" style="margin-bottom: 12px" />
    <p class="hint">
      <strong>Destinations</strong>
      <a-tooltip title="Calls try the destinations in order. If a destination fails or does not answer, the next one is tried.">
        <question-circle-outlined class="qmark" />
      </a-tooltip>
      — calls try the destinations in order; the failover time and the continue-on-fail Q.850 codes decide when the next one is tried.
      <template v-if="!readOnly">Drag a card by its header to reorder.</template>
    </p>

    <draggable v-model="draft" item-key="id" handle=".drag" :disabled="readOnly" ghost-class="ghost">
      <template #item="{ element, index }">
        <div class="dest-card">
          <div class="dest-head">
            <span class="drag" :class="{ off: readOnly }"><holder-outlined /> Drag to reorder</span>
            <span class="dest-idx">{{ index + 1 }} · {{ typeLabel(element.type) }}</span>
            <a-button
v-if="!readOnly"
type="text"
size="small"
class="trash"
:disabled="draft.length < 2"
@click="draft.splice(index, 1)"><delete-outlined /></a-button>
          </div>
          <div class="dest-body">
            <div class="row">
              <label>Destination:</label>
              <div class="ctl">
                <a-select
                  v-if="['dialplan', 'callflow'].includes(element.type)"
                  v-model:value="element.data"
                  :options="valueOptions(element)"
                  :disabled="readOnly"
                  show-search
                  option-filter-prop="label"
                  style="width: 100%" />
                <a-select
                  v-else-if="element.type === 'hangup'"
                  v-model:value="element.data"
                  :options="q850Options"
                  :disabled="readOnly"
                  style="width: 100%" />
                <a-input v-else v-model:value="element.data" :disabled="readOnly" :addon-before="prefix(element.type)" />
                <div v-if="element.type === 'pstn'" class="note">
                  <warning-outlined /> Calls are charged: the outbound leg is rated per your rate card.
                  <a-tag v-if="countryText(element)" :color="countryOk(element) ? 'blue' : 'red'" style="margin-left: 6px">{{ countryText(element) }}</a-tag>
                </div>
                <div v-if="element.type === 'fax_to_email'" class="note"><warning-outlined /> An additional monthly fee applies (Fax2Email add-on on your offering).</div>
              </div>
            </div>
            <template v-if="['sip_trunk', 'pstn', 'fax_to_email'].includes(element.type)">
              <div class="row">
                <label>Inbound Caller ID Format:</label>
                <div class="ctl"><a-select v-model:value="element.inboundCid" :options="cidOptions" :disabled="readOnly" style="width: 100%" /></div>
              </div>
              <div class="row">
                <label>Destination Format:</label>
                <div class="ctl"><a-select v-model:value="element.destFormat" :options="cidOptions" :disabled="readOnly" style="width: 100%" /></div>
              </div>
            </template>
            <div class="row">
              <label>Continue on Fail: <a-tooltip title="If the destination fails with one of these Q.850 cause codes, the next destination is tried. Empty = use the default behaviour."><question-circle-outlined class="qmark" /></a-tooltip></label>
              <div class="ctl">
                <a-select
                  v-model:value="element.cof"
                  mode="multiple"
                  :options="q850"
                  :disabled="readOnly"
                  placeholder="-- Set optional Continue On Fail Q.850 Codes --"
                  style="width: 100%" />
              </div>
            </div>
            <div class="row">
              <label>RURI: <a-tooltip title="Optional. Overrides the SIP Request-URI sent to the destination."><question-circle-outlined class="qmark" /></a-tooltip></label>
              <div class="ctl"><a-input v-model:value="element.ruri" :disabled="readOnly" /></div>
            </div>
            <div class="row">
              <label>Failover Time:</label>
              <div class="ctl">
                <a-select v-model:value="element.failover" :options="failoverOptions" :disabled="readOnly" style="width: 100%" />
                <div v-if="index === draft.length - 1" class="note">Last destination: nothing to fail over to.</div>
              </div>
            </div>
            <template v-if="['sip_trunk', 'pstn', 'fax_to_email'].includes(element.type)">
              <div class="row">
                <label>Caller ID Header:</label>
                <div class="ctl"><a-select v-model:value="element.cidHeader" :options="cidHeaders" :disabled="readOnly" style="width: 100%" /></div>
              </div>
              <div class="row">
                <label>Progress Timeout:</label>
                <div class="ctl"><a-input-number v-model:value="element.progressTimeout" :min="1" :max="60" :disabled="readOnly" style="width: 100px" /> <span class="note">seconds</span></div>
              </div>
            </template>
          </div>
        </div>
      </template>
    </draggable>

    <a-button v-if="!readOnly" type="dashed" style="margin: 4px 0 16px" @click="openAdd"><plus-outlined /> Add destination</a-button>

    <div v-if="!readOnly" style="margin-top: 8px">
      <a-button type="primary" :loading="saving" :disabled="!dirty || !valid" @click="save">Save routing</a-button>
      <a-button style="margin-left: 8px" :disabled="!dirty" @click="reset">Reset</a-button>
      <span v-if="!valid" class="err">Every destination needs a value.</span>
      <span v-if="dirty && valid" class="note" style="margin-left: 12px">Changes can take up to 5 minutes to go live. The emergency address is not changed.</span>
    </div>

    <!-- OTW-style "Add a Destination" -->
    <a-modal
      v-model:visible="addVisible"
      title="Add a Destination"
      :width="640"
      ok-text="Add Destination"
      :ok-button-props="{ disabled: !addOk }"
      :mask-closable="false"
      @ok="addDestination">
      <a-form layout="vertical">
        <a-form-item label="Destination Type:">
          <a-select v-model:value="add.type" :options="types" @change="onAddType" />
        </a-form-item>
        <a-form-item v-if="add.type === 'sip_trunk'" label="SIP Transport:">
          <a-radio-group v-model:value="add.transport">
            <a-radio value="UDP">UDP (default)</a-radio>
            <a-radio value="TCP">TCP</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item :label="add.type === 'hangup' ? 'Hangup cause (Q.850):' : 'Destination Data:'">
          <a-select
v-if="['dialplan', 'callflow'].includes(add.type)"
v-model:value="add.data"
:options="valueOptions(add)"
show-search
option-filter-prop="label"
placeholder="Select" />
          <a-select v-else-if="add.type === 'hangup'" v-model:value="add.data" :options="q850Options" />
          <a-input v-else v-model:value="add.data" :placeholder="placeholder(add.type)" />
        </a-form-item>
        <a-alert
v-if="add.type === 'pstn'"
type="warning"
show-icon
style="margin-bottom: 12px"
message="Calls charged: the outbound leg is charged per your rate card."
:description="'Forwarding is limited to: ' + allowedCountries + '. ' + (admin ? 'As an admin you can override this for the customer.' : 'Ask your provider to allow other countries.')" />
        <a-alert v-if="addError" type="error" show-icon :message="addError" style="margin-bottom: 12px" />
        <div class="help" v-html="helpHtml(add.type)" />
      </a-form>
    </a-modal>
  </div>
</template>

<script>
import draggable from 'vuedraggable'
import { DEST_TYPES, CID_FORMATS, FAILOVER_OPTIONS, CID_HEADERS, Q850, DEST_PREFIX, routeDefaults, countryOf, COUNTRIES } from '../constants'
import { fromApi, toApi } from '../destinations'

let seq = 0
const HELP = {
  sip_trunk: `<p>This MUST be a valid SIP URI in the form <b>username@realm</b>.</p><p>Username can be:</p><ul><li>A SIP trunk number</li><li>A phone number</li><li><code>\${destination_number}</code> This matches the actual dialled number in a number range</li></ul><p>The realm can be:</p><ul><li>A hosted SIP realm if using a SIP trunk number as the username, e.g. sip.netsip.net.au</li><li>An IP address</li><li>A domain name</li></ul><p>For example:</p><pre>10020@sip.netsip.net.au\n6186170508#@203.1.2.3\n6186170508#@mydomainname.com.au\n\${destination_number}@hostnameorip.com</pre>`,
  fax_to_email: '<p>Incoming faxes are converted to PDF and e-mailed to this address.</p><p><b>An additional monthly fee applies</b> for each number using Fax2Email.</p>',
  pstn: '<p>Redirect the call to another telephone number in E.164 format, for example <code>61412345678</code>.</p><p><b>Calls are charged:</b> the outbound leg is rated as an outbound call on your rate card, for as long as the redirected call lasts.</p><p>Only countries on your whitelist are allowed.</p>',
  hangup: '<p>The call is ended immediately with the selected Q.850 cause code. Use it as the last destination to give callers a clean busy or out-of-service signal.</p>',
  voicemail: '<p>Enter the e-mail address of the mailbox owner. Callers can leave a message, which is sent to this address as an audio file.</p>',
  dialplan: '<p>Choose one of your existing dialplans. To create a new dialplan use the Dialplans page in the Voice menu.</p>',
  callflow: '<p>Choose one of the existing call flows (time-of-day and conditional routing). Call flows are set up by your provider; they cannot be edited here.</p>'
}
const norm = (list) => JSON.stringify(list.map(d => ({ type: d.type, data: d.data, transport: d.transport, inboundCid: d.inboundCid, destFormat: d.destFormat, cof: d.cof, ruri: d.ruri, failover: d.failover, cidHeader: d.cidHeader, progressTimeout: d.progressTimeout })))

// The OTW-style destination editor (DESIGN 8.2), without any data source: the page passes the number's destinations in the API shape
// (spi.Destination) plus the choices it may offer, and receives the whole ordered list back through `save`. Saving is the page's job
// (updateVoiceNumberRouting), because the server re-checks ownership, destination classes and the PSTN country whitelist.
export default {
  name: 'VoiceRoutingEditor',
  components: { draggable },
  props: {
    destinations: { type: Array, required: true },
    readOnly: { type: Boolean, default: false },
    readOnlyReason: { type: String, default: '' },
    ownTrunks: { type: Array, default: () => [] },
    dialplans: { type: Array, default: () => [] },
    callFlows: { type: Array, default: () => [] },
    allowedCountries: { type: Array, default: () => ['AU'] },
    // admins may type free-form SIP URIs and forward to any country
    freeform: { type: Boolean, default: false },
    saving: { type: Boolean, default: false }
  },
  emits: ['save'],
  data () {
    return {
      draft: [],
      types: DEST_TYPES.map(t => ({ value: t.value, label: t.label })),
      cidOptions: CID_FORMATS,
      failoverOptions: FAILOVER_OPTIONS,
      cidHeaders: CID_HEADERS,
      q850: Q850,
      addVisible: false,
      addError: '',
      add: { type: 'sip_trunk', transport: 'UDP', data: '' }
    }
  },
  computed: {
    admin () { return this.freeform },
    q850Options () { return Q850 },
    allowedCountriesText () { return this.allowedCountries.map(c => (COUNTRIES.find(x => x.code === c) || { name: c }).name).join(', ') || 'none' },
    dirty () { return norm(this.draft) !== norm(this.destinations.map(this.toDraft)) },
    valid () { return this.draft.length > 0 && this.draft.every(d => d.data !== '' && d.data !== undefined && d.data !== null) },
    addOk () { return this.add.data !== '' && this.add.data !== undefined && this.add.data !== null }
  },
  watch: {
    destinations: { immediate: true, handler () { this.reset() } }
  },
  methods: {
    toDraft (d) {
      return { ...routeDefaults(), ...fromApi(d), id: 'n' + (++seq) }
    },
    reset () { this.draft = this.destinations.map(this.toDraft) },
    typeLabel (t) { return (DEST_TYPES.find(x => x.value === t) || {}).label },
    prefix (t) { return DEST_PREFIX[t] },
    placeholder (t) { return { sip_trunk: '10020@sip.netsip.net.au', fax_to_email: 'faxes@example.com', pstn: '61412345678', voicemail: 'name@example.com' }[t] },
    helpHtml (t) { return HELP[t] },
    countryText (el) { const c = countryOf(el.data); return c ? c.name : (el.data ? 'unknown country' : '') },
    countryOk (el) { const c = countryOf(el.data); return !!c && this.allowedCountries.includes(c.code) },
    valueOptions (el) {
      if (el.type === 'dialplan') return this.dialplans.map(d => ({ value: String(d.id), label: d.name }))
      return this.callFlows.map(d => ({ value: String(d.id), label: d.name }))
    },
    onAddType () {
      this.add.data = this.add.type === 'hangup' ? '16' : ''
      this.addError = ''
    },
    openAdd () {
      this.add = { type: 'sip_trunk', transport: 'UDP', data: '' }
      this.addError = ''
      this.addVisible = true
    },
    redirectError (data) {
      const c = countryOf(data)
      if (!c) return 'Enter the number in E.164 format, for example 61412345678.'
      if (!this.allowedCountries.includes(c.code)) {
        return 'Forwarding to ' + c.name + ' (+' + c.prefix + ') is not allowed for this customer. Allowed: ' + this.allowedCountriesText + '.'
      }
      return ''
    },
    sipError (data) {
      if (!/^[^@\s]+@[^@\s]+$/.test(data)) return 'This must be a valid SIP URI in the form username@realm.'
      const m = /^(\d+)@sip\.netsip\.net\.au$/.exec(data)
      if (!this.freeform && !(m && this.ownTrunks.some(t => String(t.sipUser) === m[1]))) return 'Choose one of your own trunks (user@sip.netsip.net.au). Other SIP URIs are set by your provider.'
      return ''
    },
    addDestination () {
      if (this.add.type === 'pstn') {
        const e = this.redirectError(this.add.data)
        if (e && !(this.freeform && countryOf(this.add.data))) { this.addError = e; return }
      }
      if (this.add.type === 'sip_trunk') {
        const e = this.sipError(this.add.data)
        if (e) { this.addError = e; return }
      }
      this.draft.push({ ...routeDefaults(), id: 'n' + (++seq), type: this.add.type, transport: this.add.transport, data: this.add.data, failover: this.add.type === 'pstn' ? 120 : -1 })
      this.addVisible = false
    },
    save () {
      const bad = this.draft.filter(d => d.type === 'pstn' && this.redirectError(d.data))
      if (bad.length && !this.freeform) {
        this.$message.error(this.redirectError(bad[0].data))
        return
      }
      this.$emit('save', this.draft.map(toApi))
    }
  }
}
</script>

<style scoped>
.hint { color: rgba(0, 0, 0, 0.65); }
.qmark { color: #262626; margin-left: 4px; cursor: help; }
.dest-card { border: 1px solid #13a8a8; border-radius: 4px; margin-bottom: 16px; background: #fff; }
.dest-head { background: #13a8a8; color: #fff; padding: 6px 12px; display: flex; align-items: center; gap: 16px; }
.dest-head .drag { cursor: grab; }
.dest-head .drag.off { cursor: default; opacity: 0.5; }
.dest-head .dest-idx { flex: 1; opacity: 0.9; }
.dest-head .trash { color: #fff; }
.dest-body { padding: 12px 16px; }
.row { display: flex; align-items: flex-start; gap: 12px; margin-bottom: 10px; }
.row label { width: 190px; text-align: right; padding-top: 5px; font-weight: 500; flex-shrink: 0; }
.row .ctl { flex: 1; min-width: 0; }
.note { color: rgba(0, 0, 0, 0.55); font-size: 12px; margin-top: 4px; }
.help { background: #f6ffed; border: 1px solid #b7eb8f; color: #135200; padding: 10px 14px; border-radius: 4px; font-size: 13px; max-height: 440px; overflow: auto; }
.help :deep(pre) { background: transparent; margin: 0; color: inherit; }
.help :deep(p) { margin: 0 0 6px; }
.help :deep(ul) { margin: 0 0 6px; padding-left: 20px; }
.ghost { opacity: 0.4; }
.err { color: #f5222d; margin-left: 12px; }
</style>
