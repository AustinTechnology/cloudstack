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
  <a-spin :spinning="loading">
    <div class="wizard">
      <a-steps :current="step" size="small" style="margin-bottom: 20px">
        <a-step :title="$t('label.fileserver.wizard.server')" />
        <a-step :title="$t('label.fileserver.wizard.join')" />
        <a-step :title="$t('label.fileserver.wizard.share')" />
        <a-step :title="$t('label.fileserver.wizard.create')" />
      </a-steps>

      <!-- Step 1: the server -->
      <div v-show="step === 0">
        <div v-if="!isNormalUserOrProject">
          <ownership-selection @fetch-owner="fetchOwnerOptions" />
        </div>
        <a-form layout="vertical" :model="form" :ref="serverRef" :rules="serverRules">
          <a-row :gutter="16">
            <a-col :xs="24" :md="12">
              <a-form-item name="name" :label="$t('label.name')">
                <a-input v-model:value="form.name" v-focus="true" @change="suggestHostname" />
              </a-form-item>
            </a-col>
            <a-col :xs="24" :md="12">
              <a-form-item name="hostname" :label="$t('label.fileserver.hostname')">
                <a-input v-model:value="form.hostname" :maxlength="15" @change="hostnameEdited = true" />
                <div class="hint">{{ $t('label.fileserver.hostname.hint') }}</div>
              </a-form-item>
            </a-col>
          </a-row>
          <a-form-item name="description" :label="$t('label.description')">
            <a-input v-model:value="form.description" />
          </a-form-item>
          <a-form-item name="zoneid" :label="$t('label.zoneid')">
            <a-select
v-model:value="form.zoneid"
:loading="zoneLoading"
showSearch
optionFilterProp="label"
:options="zones.map(z => ({ value: z.id, label: z.name }))"
@change="onZone" />
          </a-form-item>
          <a-form-item name="networkid" :label="$t('label.fileserver.network')">
            <a-select
v-model:value="form.networkid"
:loading="networkLoading"
showSearch
optionFilterProp="label"
@change="onNetwork"
              :options="networks.map(n => ({ value: n.id, label: n.name + ' (' + (n.vpcid ? 'VPC tier' : n.type) + ')' }))" />
            <div class="hint">{{ $t('message.fileserver.network.hint') }}</div>
          </a-form-item>
          <div v-if="isL2">
            <a-alert type="info" showIcon :message="$t('message.fileserver.l2.hint')" style="margin-bottom: 12px" />
            <a-row :gutter="16">
              <a-col :xs="24" :md="8"><a-form-item name="ipaddress" :label="$t('label.ipaddress')"><a-input v-model:value="form.ipaddress" /></a-form-item></a-col>
              <a-col :xs="24" :md="8"><a-form-item name="netmask" :label="$t('label.netmask')"><a-input v-model:value="form.netmask" /></a-form-item></a-col>
              <a-col :xs="24" :md="8"><a-form-item name="gateway" :label="$t('label.gateway')"><a-input v-model:value="form.gateway" /></a-form-item></a-col>
            </a-row>
          </div>
          <a-form-item name="dnsservers" :label="$t('label.fileserver.dnsservers')">
            <a-input v-model:value="form.dnsservers" placeholder="10.1.0.10, 10.1.0.11" />
            <div class="hint">{{ $t('label.fileserver.dnsservers.hint') }}</div>
          </a-form-item>
          <a-form-item name="allowedcidrs" :label="$t('label.fileserver.allowedcidrs')">
            <a-input v-model:value="form.allowedcidrs" />
            <div class="hint">{{ $t('label.fileserver.allowedcidrs.hint') }}</div>
          </a-form-item>
          <a-row :gutter="16">
            <a-col :xs="24" :md="12">
              <a-form-item name="serviceofferingid" :label="$t('label.fileserver.gateway.size')">
                <a-select
v-model:value="form.serviceofferingid"
:loading="serviceofferingLoading"
showSearch
optionFilterProp="label"
                  :options="serviceofferings.map(o => ({ value: o.id, label: o.displaytext || o.name }))"
@change="runPrecheck" />
              </a-form-item>
            </a-col>
            <a-col :xs="24" :md="12">
              <a-form-item name="diskofferingid" :label="$t('label.fileserver.storage.tier')">
                <a-select
v-model:value="form.diskofferingid"
:loading="diskofferingLoading"
showSearch
optionFilterProp="label"
                  :options="diskofferings.map(o => ({ value: o.id, label: o.displaytext || o.name }))"
@change="onDiskOffering" />
              </a-form-item>
            </a-col>
          </a-row>
          <a-form-item v-if="customDiskOffering" name="size" :label="$t('label.sizegb')">
            <a-input-number v-model:value="form.size" :min="1" style="width: 160px" />
            <span class="hint inline">{{ $t('message.fileserver.size.grow.only') }}</span>
          </a-form-item>
        </a-form>
        <a-alert v-if="precheck && precheck.ok && !precheck.partial" type="success" showIcon :message="$t('message.fileserver.precheck.ok')" />
        <a-alert v-else-if="precheck && precheck.ok" type="info" showIcon :message="$t('message.fileserver.precheck.partial')" />
        <a-alert v-else-if="precheck" type="error" showIcon :message="$t(precheck.reason)" />
      </div>

      <!-- Step 2: join the directory -->
      <div v-show="step === 1">
        <a-alert type="info" showIcon :message="$t('message.fileserver.directory.requirements')" style="margin-bottom: 12px" />
        <a-checkbox v-model:checked="doJoin" style="margin-bottom: 12px">{{ $t('label.fileserver.wizard.join.now') }}</a-checkbox>
        <join-form v-show="doJoin" ref="joinForm" />
      </div>

      <!-- Step 3: the first share -->
      <div v-show="step === 2">
        <a-alert v-if="!doJoin" type="info" showIcon :message="$t('message.fileserver.wizard.share.needs.join')" style="margin-bottom: 12px" />
        <a-checkbox v-model:checked="doShare" :disabled="!doJoin" style="margin-bottom: 12px">{{ $t('label.fileserver.wizard.share.now') }}</a-checkbox>
        <a-form v-show="doShare && doJoin" layout="vertical" :model="shareForm" :ref="shareRef" :rules="shareRules">
          <a-form-item name="name" :label="$t('label.name')">
            <a-input v-model:value="shareForm.name" />
            <div class="hint">{{ $t('label.fileserver.share.name.hint') }}</div>
          </a-form-item>
          <a-form-item name="description" :label="$t('label.description')">
            <a-input v-model:value="shareForm.description" :maxlength="255" />
          </a-form-item>
          <a-form-item v-for="level in ['fullcontrol', 'change', 'read']" :key="level" :label="$t('label.fileserver.share.' + level)">
            <a-select v-model:value="shareForm[level]" mode="tags" :tokenSeparators="[',']" :placeholder="$t('label.fileserver.share.principals.placeholder')" />
          </a-form-item>
          <div class="hint">{{ $t('message.fileserver.share.acl.default') }}</div>
        </a-form>
      </div>

      <!-- Step 4: progress -->
      <div v-show="step === 3">
        <p>{{ $t('message.fileserver.wizard.keepopen') }}</p>
        <a-steps direction="vertical" size="small" :current="phaseIndex" :status="failed ? 'error' : 'process'">
          <a-step v-for="p in phases" :key="p.key" :title="$t('label.fileserver.wizard.phase.' + p.key)" :description="p.note" :status="p.status" />
        </a-steps>
        <a-alert v-if="failed" type="error" showIcon :message="failed" style="margin-top: 12px" />
        <a-alert v-if="finished && !failed" type="success" showIcon :message="$t('message.fileserver.wizard.done')" style="margin-top: 12px" />
        <connect-info v-if="finished && created" :server="created" :shareName="shareDone ? shareForm.name : ''" style="margin-top: 16px" />
      </div>

      <div class="action-button">
        <a-button v-if="step === 0" @click="$emit('close-action')">{{ $t('label.cancel') }}</a-button>
        <a-button v-if="step > 0 && step < 3" @click="step--">{{ $t('label.previous') }}</a-button>
        <a-button v-if="step < 2" type="primary" :disabled="step === 0 && precheck && !precheck.ok" @click="next">{{ $t('label.next') }}</a-button>
        <a-button v-if="step === 2" type="primary" @click="start">{{ $t('label.fileserver.wizard.create') }}</a-button>
        <a-button v-if="step === 3" :type="finished ? 'primary' : 'default'" @click="close">{{ finished ? $t('label.close') : $t('label.fileserver.wizard.background') }}</a-button>
      </div>
    </div>
  </a-spin>
</template>

<script>
import { ref, reactive } from 'vue'
import { getAPI, postAPI } from '@/api'
import store from '@/store'
import OwnershipSelection from '@/views/compute/wizard/OwnershipSelection.vue'
import { asArray, waitForJob, waitForFileServerJob, joinDomain, listFileServer, listJobs } from './fileServerApi'
import { validNetbios, validShareName, validDnsServers, validCidrs, placementCheck, csvList } from './fileServerModel'
import JoinForm from './JoinForm.vue'
import ConnectInfo from './ConnectInfo.vue'

// Create wizard (DESIGN 4.1, 6.1): server, then join, then the first share. They are three separate API calls (a failed join does not roll the
// server back), chained here with a progress list. The placement pre-check (DESIGN 7.1) refuses a network that cannot host a Proxmox gateway.
export default {
  name: 'CreateFileServer',
  components: { OwnershipSelection, JoinForm, ConnectInfo },
  props: { resource: { type: Object, default: () => ({}) } },
  inject: ['parentFetchData'],
  emits: ['close-action'],
  data () {
    return {
      owner: {
        projectid: store.getters.project?.id,
        domainid: store.getters.project?.id ? null : store.getters.userInfo.domainid,
        account: store.getters.project?.id ? null : store.getters.userInfo.account
      },
      step: 0,
      loading: false,
      zones: [],
      zoneLoading: false,
      networks: [],
      networkLoading: false,
      serviceofferings: [],
      serviceofferingLoading: false,
      diskofferings: [],
      diskofferingLoading: false,
      customDiskOffering: false,
      hosts: null,
      precheck: null,
      hostnameEdited: false,
      doJoin: true,
      doShare: true,
      phases: [],
      failed: '',
      finished: false,
      created: null,
      shareDone: false
    }
  },
  computed: {
    isNormalUserOrProject () {
      return ['User'].includes(this.$store.getters.userInfo.roletype) || store.getters.project?.id
    },
    selectedNetwork () {
      return this.networks.find(n => n.id === this.form.networkid)
    },
    isL2 () {
      return !!this.selectedNetwork && this.selectedNetwork.type === 'L2'
    },
    phaseIndex () {
      const i = this.phases.findIndex(p => p.status === 'process')
      return i < 0 ? this.phases.length : i
    }
  },
  created () {
    this.serverRef = ref()
    this.shareRef = ref()
    this.form = reactive({ name: '', hostname: '', description: '', dnsservers: '', allowedcidrs: '', size: undefined })
    this.shareForm = reactive({ name: '', description: '', fullcontrol: [], change: [], read: [] })
    this.serverRules = {
      name: [{ required: true, message: this.$t('label.required') }],
      hostname: [{ validator: async (r, v) => validNetbios(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.hostname.invalid')) }],
      zoneid: [{ required: true, message: this.$t('message.error.zone') }],
      networkid: [{ required: true, message: this.$t('label.required') }],
      serviceofferingid: [{ required: true, message: this.$t('label.required') }],
      diskofferingid: [{ required: true, message: this.$t('label.required') }],
      size: [{ validator: async (r, v) => (!this.customDiskOffering || v > 0) ? Promise.resolve() : Promise.reject(this.$t('message.error.custom.disk.size')) }],
      dnsservers: [{ validator: async (r, v) => validDnsServers(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.dnsservers.invalid')) }],
      allowedcidrs: [{ validator: async (r, v) => validCidrs(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.cidrs.invalid')) }],
      ipaddress: [{ validator: async (r, v) => (!this.isL2 || v) ? Promise.resolve() : Promise.reject(this.$t('label.required')) }],
      netmask: [{ validator: async (r, v) => (!this.isL2 || v) ? Promise.resolve() : Promise.reject(this.$t('label.required')) }],
      gateway: [{ validator: async (r, v) => (!this.isL2 || v) ? Promise.resolve() : Promise.reject(this.$t('label.required')) }]
    }
    this.shareRules = {
      name: [{ validator: async (r, v) => (!this.doShare || validShareName(v)) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.share.name.invalid')) }]
    }
    this.fetchZones()
  },
  beforeUnmount () {
    this.gone = true
  },
  methods: {
    fetchOwnerOptions (o) {
      this.owner = {}
      if (o.selectedAccountType === 'Account') {
        if (!o.selectedAccount) return
        this.owner.account = o.selectedAccount
        this.owner.domainid = o.selectedDomain
      } else if (o.selectedAccountType === 'Project') {
        if (!o.selectedProject) return
        this.owner.projectid = o.selectedProject
      }
      if (o.initialized && this.form.zoneid) this.onZone(this.form.zoneid)
    },
    ownerParams (p) {
      p.domainid = this.owner.domainid
      if (this.owner.projectid) p.projectid = this.owner.projectid
      else p.account = this.owner.account
      return p
    },
    suggestHostname () {
      if (this.hostnameEdited) return
      this.form.hostname = (this.form.name || '').replace(/[^A-Za-z0-9-]/g, '').toUpperCase().slice(0, 15)
    },
    fetchZones () {
      this.zoneLoading = true
      getAPI('listZones', { showicon: true }).then(json => {
        this.zones = asArray(json.listzonesresponse.zone).filter(z => z.allocationstate === 'Enabled' && z.networktype === 'Advanced' && z.securitygroupsenabled === false)
        if (this.zones.length) {
          this.form.zoneid = this.zones[0].id
          this.onZone(this.form.zoneid)
        }
      }).finally(() => { this.zoneLoading = false })
    },
    onZone (zoneid) {
      this.fetchHosts(zoneid)
      this.fetchServiceOfferings(zoneid)
      this.fetchDiskOfferings(zoneid)
      this.fetchNetworks(zoneid)
    },
    // Only an admin can list hosts. For anyone else the pre-check is the network type and L2 address only; the planner has the last word.
    fetchHosts (zoneid) {
      this.hosts = null
      if (!('listHosts' in this.$store.getters.apis)) return
      getAPI('listHosts', { zoneid, type: 'Routing', hypervisor: 'External' }).then(json => {
        this.hosts = asArray(json.listhostsresponse.host)
        this.runPrecheck()
      }).catch(() => { this.hosts = null })
    },
    // The File Server offerings are named "File Server ..." (DESIGN 4.3). Offer only those when they exist; the server enforces the allow list anyway.
    fetchServiceOfferings (zoneid) {
      this.serviceofferingLoading = true
      getAPI('listServiceOfferings', this.ownerParams({ zoneid, listall: true })).then(json => {
        const all = asArray(json.listserviceofferingsresponse.serviceoffering).filter(o => o.iscustomized === false && o.offerha === true)
        const named = all.filter(o => /file\s*server/i.test(o.name + ' ' + (o.displaytext || '')))
        this.serviceofferings = named.length ? named : all
        this.form.serviceofferingid = this.serviceofferings.length ? this.serviceofferings[0].id : undefined
        this.runPrecheck()
      }).finally(() => { this.serviceofferingLoading = false })
    },
    // Standard SSD and Premium HDD are the two data tiers (DESIGN 4.3).
    fetchDiskOfferings (zoneid) {
      this.diskofferingLoading = true
      getAPI('listDiskOfferings', this.ownerParams({ zoneid, listall: true })).then(json => {
        const all = asArray(json.listdiskofferingsresponse.diskoffering)
        const tiers = all.filter(o => /standard\s*ssd|premium\s*hdd/i.test(o.name + ' ' + (o.displaytext || '')))
        this.diskofferings = tiers.length ? tiers : all
        this.form.diskofferingid = this.diskofferings.length ? this.diskofferings[0].id : undefined
        this.onDiskOffering(this.form.diskofferingid)
      }).finally(() => { this.diskofferingLoading = false })
    },
    onDiskOffering (id) {
      const o = this.diskofferings.find(x => x.id === id)
      this.customDiskOffering = !!(o && o.iscustomized)
    },
    fetchNetworks (zoneid) {
      this.networkLoading = true
      getAPI('listNetworks', this.ownerParams({ zoneid, canusefordeploy: true })).then(json => {
        this.networks = asArray(json.listnetworksresponse.network).filter(n => n.type === 'L2' || n.type === 'Isolated')
        this.form.networkid = this.networks.length ? this.networks[0].id : undefined
        this.runPrecheck()
        if (!this.networks.length) this.precheck = { ok: false, reason: 'message.fileserver.precheck.nonetwork' }
      }).finally(() => { this.networkLoading = false })
    },
    onNetwork () {
      this.runPrecheck()
    },
    runPrecheck () {
      const offering = this.serviceofferings.find(o => o.id === this.form.serviceofferingid)
      this.precheck = placementCheck(this.selectedNetwork, offering, this.hosts,
        { ipaddress: this.form.ipaddress, netmask: this.form.netmask, gateway: this.form.gateway })
    },
    next () {
      if (this.step === 0) {
        this.runPrecheck()
        if (this.precheck && !this.precheck.ok) return
        this.serverRef.value.validate().then(() => { this.step = 1 }).catch(() => {})
      } else if (this.step === 1) {
        if (this.doJoin && !this.$refs.joinForm.params()) return
        if (!this.doJoin) this.doShare = false
        this.step = 2
      }
    },
    close () {
      this.parentFetchData()
      this.$emit('close-action')
    },
    setPhase (key, status, note) {
      const p = this.phases.find(x => x.key === key)
      if (p) {
        p.status = status
        p.note = note || ''
      }
    },
    async start () {
      if (this.doJoin && this.doShare) {
        try {
          await this.shareRef.value.validate()
        } catch (e) {
          return
        }
      }
      const joinParams = this.doJoin ? this.$refs.joinForm.params() : null
      if (this.doJoin && !joinParams) return
      this.phases = [{ key: 'server', status: 'process' }, { key: 'ready', status: 'wait' }]
      if (this.doJoin) this.phases.push({ key: 'join', status: 'wait' })
      if (this.doJoin && this.doShare) this.phases.push({ key: 'share', status: 'wait' })
      this.step = 3
      this.failed = ''
      this.finished = false
      let phase = 'server'
      try {
        const f = this.form
        const data = this.ownerParams({
          name: f.name,
          description: f.description || undefined,
          zoneid: f.zoneid,
          serviceofferingid: f.serviceofferingid,
          diskofferingid: f.diskofferingid,
          networkid: f.networkid,
          size: this.customDiskOffering ? f.size : undefined,
          filesystem: 'btrfs',
          hostname: f.hostname,
          dnsservers: csvList(f.dnsservers).join(',')
        })
        if (f.allowedcidrs) data.allowedcidrs = f.allowedcidrs
        if (this.isL2) {
          data.ipaddress = f.ipaddress
          data.netmask = f.netmask
          data.gateway = f.gateway
        }
        const json = await postAPI('createFileServer', data)
        const result = await waitForJob(json.createfileserverresponse.jobid)
        const made = (result && (result.fileserver || result.sharedfilesystem)) || {}
        let id = made.id
        if (!id) {
          const all = await getAPI('listFileServers', this.ownerParams({ listall: true }))
          const match = asArray(all.listfileserversresponse.fileserver).find(s => s.name === f.name)
          id = match && match.id
        }
        if (!id) throw new Error(this.$t('message.fileserver.wizard.noid'))
        this.setPhase('server', 'finish')

        phase = 'ready'
        this.setPhase('ready', 'process')
        this.created = await this.waitReady(id)
        this.setPhase('ready', 'finish')
        this.parentFetchData()

        if (joinParams) {
          phase = 'join'
          this.setPhase('join', 'process')
          const since = Date.now()
          const job = await joinDomain({ id, ...joinParams })
          joinParams.password = ''
          this.$refs.joinForm.clear()
          const done = await waitForFileServerJob(id, job && job.id, 'directory.join', since)
          if (done.state !== 'Completed') throw new Error(done.result || done.state)
          this.created = await listFileServer(id)
          this.setPhase('join', 'finish')
        }
        if (joinParams && this.doShare) {
          phase = 'share'
          this.setPhase('share', 'process')
          const s = this.shareForm
          const p = { fileserverid: id, name: s.name }
          if (s.description) p.description = s.description
          ;['fullcontrol', 'change', 'read'].forEach(l => { if (s[l].length) p[l] = s[l].join(',') })
          const sj = await postAPI('createFileShare', p)
          await waitForJob(sj.createfileshareresponse.jobid)
          this.shareDone = true
          this.setPhase('share', 'finish')
        }
        this.finished = true
      } catch (e) {
        this.failed = this.$t('message.fileserver.wizard.failed.' + phase) + ' ' + (e && e.message ? e.message : '')
        this.setPhase(phase, 'error')
        this.finished = true
      } finally {
        this.parentFetchData()
      }
    },
    // The gateway is Ready once the stock job is done and the bootstrap job has finished: no file server job is Running any more.
    async waitReady (id) {
      const started = Date.now()
      while (!this.gone && Date.now() - started < 30 * 60 * 1000) {
        const s = await listFileServer(id)
        if (s && s.state === 'Error') throw new Error(this.$t('message.fileserver.wizard.error.state'))
        if (s && s.state === 'Ready') {
          const running = await listJobs(id, 'Running')
          if (running.length === 0) return s
        }
        await new Promise(resolve => setTimeout(resolve, 4000))
      }
      throw new Error(this.$t('message.fileserver.wizard.timeout'))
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
.hint.inline { margin-left: 8px; }
.action-button { margin-top: 16px; text-align: right; button + button { margin-left: 8px; } }
</style>
