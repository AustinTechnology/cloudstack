<!--
  Licensed to the Apache Software Foundation (ASF) under one
  or more contributor license agreements. See the NOTICE file
  distributed with this work for additional information regarding
  copyright ownership. The ASF licenses this file to You under the Apache License, Version 2.0.
-->
<template>
  <a-spin :spinning="loading">
    <a-card title="Hyper-V → Proxmox migration">
      <a-alert type="warning" show-icon message="Root-admin tool. Read-only inventory is safe; migration writes stay blocked until the vault, pinned node transport, and CloudStack hold/rehome guard all report ready." />
      <a-tabs v-model:activeKey="tab" @change="loadTab">
        <a-tab-pane key="sources" tab="Sources">
          <a-space><a-button @click="loadSources">Refresh</a-button><a-button type="primary" @click="editSource(null)">Add source</a-button></a-space>
          <a-table row-key="id" :data-source="sources" :columns="sourceColumns" :pagination="false">
            <template #bodyCell="{ column, record }">
              <a-space v-if="column.key === 'actions'"><a-button @click="editSource(record)">Edit</a-button><a-button danger @click="removeSource(record)">Remove</a-button></a-space>
            </template>
          </a-table>
          <a-modal v-model:visible="sourceOpen" title="Save a Hyper-V source" ok-text="Save source" @ok="saveSource">
            <p>Enter only hosts that may receive this source’s service account. Set the password in OpenBao, not here.</p>
            <a-form-item label="Name"><a-input v-model:value="sourceForm.name" /></a-form-item>
            <a-form-item label="Existing External cluster UUID (optional)"><a-input v-model:value="sourceForm.clusterid" /></a-form-item>
            <a-form-item label="Enrolled hosts (comma-separated)"><a-input v-model:value="sourceForm.hosts" /></a-form-item>
            <a-form-item label="Authentication"><a-select v-model:value="sourceForm.transport" :options="[{ value: 'NTLM' }, { value: 'HTTPS' }]" /></a-form-item>
            <a-form-item label="TLS trust profile"><a-input v-model:value="sourceForm.trustprofile" /></a-form-item>
          </a-modal>
        </a-tab-pane>
        <a-tab-pane key="nodes" tab="Node access">
          <a-space><a-button @click="loadNodes">Refresh</a-button><a-button @click="editNode(null)">Add node access</a-button></a-space>
          <a-table row-key="id" :data-source="nodes" :columns="nodeColumns" :pagination="false">
            <template #bodyCell="{ column, record }">
              <a-space v-if="column.key === 'actions'"><a-button @click="testNode(record)">Test</a-button><a-button @click="editNode(record)">Edit</a-button><a-button danger @click="removeNode(record)">Remove</a-button></a-space>
              <a-space v-else-if="column.key === 'pinned'" wrap><IdName v-for="host in record.pinnedHosts || []" :key="host.id" :name="host.name" :id="host.id" /></a-space>
              <IdName v-else-if="column.key === 'cluster'" :name="record.name" :id="record.clusterUuid" />
            </template>
          </a-table>
          <a-modal v-model:visible="nodeOpen" title="Set up access to the target nodes" ok-text="Save" @ok="saveNode">
            <p>Use a dedicated public key for this cluster. Put its private key in OpenBao under the cluster UUID. Never paste a private key here.</p>
            <a-form-item label="Target cluster UUID"><a-input v-model:value="nodeForm.cluster" :disabled="!!nodeForm.id" /></a-form-item>
            <a-form-item label="SSH user"><a-input v-model:value="nodeForm.sshuser" /></a-form-item>
            <a-form-item label="Installed engine SHA-256"><a-input v-model:value="nodeForm.enginesha256" /></a-form-item>
            <a-form-item label="Cluster public key"><a-input v-model:value="nodeForm.publickey" /></a-form-item>
            <a-form-item label="Management server IPv4 addresses, separated by commas"><a-input v-model:value="nodeForm.managementips" /></a-form-item>
            <a-form-item label="Verified host pins, one per line: host UUID=algorithm public-key"><a-textarea v-model:value="nodeForm.hostpins" /></a-form-item>
          </a-modal>
          <p>Install only the displayed restricted public-key line on each target. Verify host keys out of band before pinning. The private key is never returned.</p>
        </a-tab-pane>
        <a-tab-pane key="candidates" tab="Candidates">
          <a-space wrap>
            <a-select v-model:value="sourceId" style="min-width: 260px" placeholder="Choose Hyper-V source" @change="candidates = []">
              <a-select-option v-for="item in sources" :key="item.id" :value="item.id">{{ item.name }}</a-select-option>
            </a-select>
            <a-select v-model:value="inventoryNode" placeholder="Target cluster" style="min-width: 180px" @change="inventoryHost = undefined; candidates = []"><a-select-option v-for="n in nodes" :key="n.id" :value="n.id">{{ n.name }}</a-select-option></a-select>
            <a-select v-model:value="inventoryHost" placeholder="Pinned host" style="min-width: 180px" @change="candidates = []"><a-select-option v-for="host in inventoryHosts" :key="host.id" :value="host.id" :title="host.id">{{ host.name }}</a-select-option></a-select>
            <a-button :disabled="!sourceId || !inventoryHost" @click="loadCandidates">Inventory</a-button>
          </a-space>
          <a-table row-key="sourceGuid" :data-source="candidates" :columns="candidateColumns" :pagination="false">
            <template #bodyCell="{ column, record }">
              <IdName v-if="column.key === 'vm'" :name="record.name" :id="record.sourceGuid" />
              <template v-else-if="column.key === 'eligibility'"><a-tag :color="record.eligible ? 'green' : 'red'">{{ record.eligible ? 'Eligible' : 'Blocked' }}</a-tag><div v-for="reason in record.blockers" :key="reason">{{ reason }}</div><div v-for="warning in record.warnings" :key="warning">{{ warning }}</div></template>
              <template v-else-if="column.key === 'cloudstack'"><span v-if="record.inCloudStack">Managed · <IdName :name="record.cloudStackVmName || record.owner" :id="record.cloudStackVmId" /> · {{ record.owner }}<span v-if="record.serviceOfferingName"> · <IdName :name="record.serviceOfferingName" :id="record.serviceOfferingUuid" /></span></span><span v-else>Unmanaged</span></template>
              <template v-else-if="column.key === 'action'"><a-button type="primary" :disabled="!record.eligible" @click="beginPlan(record)">Plan migration</a-button></template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="jobs" tab="Jobs">
          <a-space><a-checkbox v-model:checked="includeArchived" @change="loadJobs">Show archived</a-checkbox><a-button @click="loadJobs">Refresh</a-button></a-space>
          <a-table row-key="id" :data-source="jobs" :columns="jobColumns" :pagination="false" @row-click="(_, row) => openJob(row)">
            <template #bodyCell="{ column, record }">
              <a-tag v-if="column.key === 'status'" :color="statusColor(record.status)">{{ record.status }}</a-tag>
              <IdName v-else-if="column.key === 'vm'" :name="record.sourceVmName" :id="record.sourceGuid" />
              <IdName v-else-if="column.key === 'host'" :name="record.targetNodeName" :id="record.targetNode" />
              <IdName v-else-if="column.key === 'cluster'" :name="record.targetClusterName" :id="record.targetClusterId" />
              <IdName v-else-if="column.key === 'job'" :name="record.id.slice(0, 8)" :id="record.id" />
              <template v-else-if="column.key === 'open'"><a-button @click="openJob(record)">Details / History</a-button></template>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <a-modal
v-model:visible="planOpen"
title="Migration plan"
width="900px"
:confirm-loading="saving"
ok-text="Review plan"
@ok="reviewPlan">
      <a-steps :current="wizardStep" size="small" style="margin-bottom: 20px">
        <a-step v-for="label in stepLabels" :key="label" :title="label" />
      </a-steps>
      <a-alert type="info" show-icon :message="stepHelp" style="margin-bottom: 16px" />
      <template v-if="wizardStep === 0">
        <p>Source: {{ sources.find(item => item.id === sourceId)?.name }}. Only the saved hosts can receive its credentials.</p>
        <a-form-item label="Target cluster"><a-select v-model:value="form.nodeAccessId" @change="resetTarget"><a-select-option v-for="n in nodes" :key="n.id" :value="n.id">{{ n.name }}</a-select-option></a-select></a-form-item>
        <a-form-item label="Pinned target node"><a-select v-model:value="form.targetNode" @change="loadTargets"><a-select-option v-for="n in wizardHosts" :key="n.id" :value="n.id" :title="n.id">{{ n.name }}</a-select-option></a-select></a-form-item>
      </template>
      <template v-else-if="wizardStep === 1">
        <p>{{ selectedCandidate.name }} <small>({{ selectedCandidate.sourceGuid }})</small></p>
        <p v-if="selectedCandidate.inCloudStack">Keep the existing record and owner: {{ selectedCandidate.owner }}.</p>
        <template v-else>
          <a-form-item label="Owner account UUID"><a-input v-model:value="form.owner" /></a-form-item>
          <a-form-item label="Service offering UUID"><a-input v-model:value="form.offering" /></a-form-item>
          <a-form-item label="Template UUID"><a-input v-model:value="form.template" /></a-form-item>
        </template>
      </template>
      <template v-else-if="wizardStep === 2">
        <a-form-item label="Temporary overlay storage"><a-select v-model:value="form.tempStorage"><a-select-option v-for="storage in temporaryStorage" :key="storage" :value="storage">{{ storage }}</a-select-option></a-select></a-form-item>
      </template>
      <template v-else-if="wizardStep === 3">
        <div v-for="disk in form.disks" :key="disk.sourceDiskId" class="disk-row">
          <span>{{ disk.sourceDiskId }} · {{ disk.path }} · {{ disk.identity }} · {{ disk.sizeBytes }} bytes<span v-if="disk.poolName"> · source pool {{ disk.poolName }}</span></span><span>{{ disk.storageTier || 'Blocked: no single source tier' }}</span>
          <a-select v-model:value="disk.choice" placeholder="Choose pool and offering"><a-select-option v-for="choice in storageChoices(disk)" :key="choice.id" :value="choice.id">{{ choice.poolName }} ({{ choice.storageId }}) · {{ choice.offeringName }}</a-select-option></a-select>
        </div>
        <a-checkbox v-model:checked="form.pathsConfirmed">I checked each disk path and its destination.</a-checkbox>
      </template>
      <template v-else-if="wizardStep === 4">
        <a-form-item label="Guest operating system"><a-select v-model:value="form.os" :options="[{value: 'win11', label: 'Windows 11 / Server 2022 or newer'}, {value: 'win10', label: 'Windows 10 / Server 2016–2019'}, {value: 'l26', label: 'Linux'}]" /></a-form-item>
        <a-checkbox v-model:checked="form.storageVirtio">The guest already has the VirtIO SCSI driver.</a-checkbox>
        <a-checkbox v-model:checked="form.networkVirtio">The guest already has the VirtIO network driver.</a-checkbox>
        <a-checkbox v-if="form.os?.startsWith('win')" v-model:checked="form.windowsReady">BitLocker is off or suspended, the recovery key is held, and this guest has no shared disks or guest cluster.</a-checkbox>
      </template>
      <template v-else-if="wizardStep === 5">
        <a-form-item label="vCPU"><a-input-number v-model:value="form.cpu" :min="2" :step="2" /></a-form-item>
        <a-form-item label="Memory (MiB)"><a-input-number v-model:value="form.memoryMiB" :min="1024" :step="1024" /></a-form-item>
        <a-checkbox v-model:checked="form.balloon">Enable memory ballooning</a-checkbox>
        <a-alert v-if="form.cpu < selectedCandidate.cpu || form.memoryMiB * 1048576 < selectedCandidate.memoryBytes" type="warning" message="This gives the VM less CPU or memory than it has on Hyper-V." />
      </template>
      <template v-else-if="wizardStep === 6">
        <div v-for="nic in form.nics" :key="nic.mac" class="disk-row">
          <span>{{ nic.mac }} · {{ nic.ip }} · VLAN {{ nic.vlan }}</span>
          <span>Proxmox bridge: vmbr2 (MAC and VLAN are kept)</span>
          <a-input v-if="!selectedCandidate.inCloudStack" v-model:value="nic.networkUuid" placeholder="CloudStack network UUID" />
          <span v-else-if="nic.networkName">CloudStack network: <IdName :name="nic.networkName" :id="nic.networkUuid" /></span>
        </div>
        <a-checkbox v-model:checked="form.qgaEnabled">Use the Windows guest agent for boot checks.</a-checkbox>
        <a-checkbox v-model:checked="form.restoreIp" :disabled="!form.qgaEnabled">Review the old IP settings after boot. Restart is a separate decision.</a-checkbox>
      </template>
      <template v-else-if="wizardStep === 7">
        <a-form-item label="Proxmox VM name"><a-input v-model:value="form.targetName" /></a-form-item>
        <a-form-item label="VM number"><a-input-number v-model:value="form.targetVmid" :min="100" /></a-form-item>
        <a-form-item label="Proxmox resource pool (optional)"><a-input v-model:value="form.resourcePool" /></a-form-item>
      </template>
      <template v-else>
        <a-descriptions bordered size="small" :column="2">
          <a-descriptions-item label="Source VM"><IdName :name="selectedCandidate?.name" :id="selectedCandidate?.sourceGuid" /> on {{ sources.find(item => item.id === sourceId)?.name }}</a-descriptions-item>
          <a-descriptions-item label="CloudStack state">{{ selectedCandidate?.inCloudStack ? `Managed · ${selectedCandidate.owner}` : 'Unmanaged; adoption required' }}</a-descriptions-item>
          <a-descriptions-item label="Target"><IdName :name="reviewName(form.targetNode)" :id="form.targetNode" /> · <IdName :name="nodes.find(n => n.id === form.nodeAccessId)?.name" :id="nodes.find(n => n.id === form.nodeAccessId)?.clusterUuid" /> / VMID {{ form.targetVmid }}</a-descriptions-item>
          <a-descriptions-item v-if="planResult?.review?.owner" label="Owner / offering"><IdName :name="reviewName(planResult.review.owner)" :id="planResult.review.owner" /> · <IdName :name="reviewName(planResult.review.serviceOffering)" :id="planResult.review.serviceOffering" /></a-descriptions-item>
          <a-descriptions-item v-if="(planResult?.review?.nics || []).length" label="Networks"><span v-for="nic in planResult.review.nics" :key="nic.mac" style="margin-right: 8px"><IdName :name="reviewName(nic.networkUuid)" :id="nic.networkUuid" /></span></a-descriptions-item>
          <a-descriptions-item label="Sizing">{{ form.cpu }} vCPU · {{ form.memoryMiB }} MiB · Cascadelake-Server-v5</a-descriptions-item>
        </a-descriptions>
        <a-table row-key="sourceDiskId" :data-source="planResult?.review?.disks || []" :columns="diskReviewColumns" :pagination="false">
          <template #bodyCell="{ column, record }">
            <IdName v-if="column.key === 'pool'" :name="reviewName(record.poolUuid) || record.destinationStorage" :id="record.poolUuid" />
            <IdName v-else-if="column.key === 'offering'" :name="reviewName(record.offeringUuid)" :id="record.offeringUuid" />
          </template>
        </a-table>
        <a-alert v-for="warning in planResult?.review?.warnings || []" :key="warning" type="warning" show-icon :message="warning" />
        <p v-if="planResult?.digest">The engine checked this plan without creating a job. Creating it saves a record; it does not prepare or start the VM.</p>
      </template>
      <template #footer>
        <a-button @click="planOpen = false">Cancel</a-button>
        <a-button v-if="wizardStep > 0" @click="wizardStep--">Back</a-button>
        <a-button v-if="wizardStep < 8" type="primary" @click="nextStep">Next</a-button>
        <a-button v-else type="primary" :loading="saving" :disabled="!canCreateJob" @click="createJob">Create migration job</a-button>
      </template>
    </a-modal>

    <a-drawer v-model:visible="jobOpen" :title="`Migration job ${activeJob?.id || ''}`" width="720">
      <template v-if="activeJob">
        <a-descriptions bordered size="small" :column="1">
          <a-descriptions-item label="Status"><a-tag :color="statusColor(activeJob.status)">{{ activeJob.status }}</a-tag></a-descriptions-item>
          <a-descriptions-item label="Phase">{{ activeJob.phaseLabel || activeJob.phase }}</a-descriptions-item>
          <a-descriptions-item label="Source"><IdName :name="activeJob.sourceVmName" :id="activeJob.sourceGuid" /> on {{ activeJob.sourceName }}</a-descriptions-item>
          <a-descriptions-item label="Target"><IdName :name="activeJob.targetNodeName" :id="activeJob.targetNode" /> · <IdName :name="activeJob.targetClusterName" :id="activeJob.targetClusterId" /> / VMID {{ activeJob.targetVmid }}</a-descriptions-item>
          <a-descriptions-item label="Revision">{{ activeJob.revision }}</a-descriptions-item>
        </a-descriptions>
        <a-alert v-if="activeJob.pendingDecision" type="warning" show-icon :message="decision?.explanation || `Decision required: ${activeJob.pendingDecision}`" />
        <a-card v-if="decision?.name" title="Next decision" style="margin-top: 12px">
          <p>{{ decision.explanation }}</p>
          <a-table v-if="decision.reviewData?.length" row-key="guid" :data-source="decision.reviewData" :columns="adapterColumns" :pagination="false" />
          <a-space v-if="decision.name === 'ip_restore' && decisionAnswer === 'yes'" direction="vertical" style="margin: 8px 0">
            <a-select v-model:value="ipHidden" placeholder="Copy from this Hyper-V adapter" style="width: 420px"><a-select-option v-for="row in adapterRows('hidden')" :key="row.guid" :value="row.guid">{{ row.mac }} · {{ row.addresses }}</a-select-option></a-select>
            <a-select v-model:value="ipSlot" placeholder="Copy to this new adapter" style="width: 420px"><a-select-option v-for="row in adapterRows('destinations')" :key="row.slot" :value="row.slot">{{ row.slot }} · {{ row.mac }}</a-select-option></a-select>
          </a-space>
          <p v-if="!decision.guardReady">You can record No. Yes is disabled until CloudStack can hold this VM and verify ownership.</p>
          <a-radio-group v-model:value="decisionAnswer"><a-radio v-for="choice in decision.choices" :key="choice" :value="choice">{{ choice }}</a-radio></a-radio-group>
          <a-alert v-if="decision.requiresConfirmation" type="error" show-icon message="This action changes guest or CloudStack state. Review the details and explicitly confirm." style="margin-top: 12px" />
          <a-checkbox v-if="decision.requiresConfirmation" v-model:checked="confirmed">I have reviewed the impact and authorize this specific action</a-checkbox>
          <a-button type="primary" :disabled="!decisionAnswer || (decisionAnswer === 'yes' && (!decision.guardReady || !confirmed || (decision.name === 'ip_restore' && !(ipHidden && ipSlot))))" :loading="saving" @click="submitDecision">Submit decision</a-button>
          <div v-if="decision.alternatives?.length" style="margin-top: 12px">
            <p>Or, instead of this decision:</p>
            <div v-for="alt in decision.alternatives" :key="alt.name" style="margin-bottom: 8px">
              <a-button danger :disabled="!decision.guardReady" :loading="saving" @click="submitAlternative(alt)">{{ alt.name }}</a-button>
              <small style="margin-left: 8px">{{ alt.explanation }}</small>
            </div>
          </div>
        </a-card>
        <a-divider>History</a-divider>
        <a-timeline><a-timeline-item v-for="event in events" :key="event.id"><b>{{ event.type }}</b> · {{ event.description }} <small>{{ event.created }} — {{ event.username }}</small></a-timeline-item></a-timeline>
        <a-space><a-button @click="loadJob">Refresh</a-button><a-button v-if="!activeJob.archived" danger @click="archiveJob">Archive (record only)</a-button><a-button v-else @click="restoreJob">Restore from archive</a-button></a-space>
      </template>
    </a-drawer>
  </a-spin>
</template>

<script>
import { h, resolveComponent } from 'vue'
import { callAPI } from '@/api'

// A resource shown by name; the UUID is in the tooltip and a click copies it.
const IdName = {
  name: 'IdName',
  props: { name: { type: String, default: undefined }, id: { type: String, default: undefined } },
  methods: {
    copy () { if (this.id && navigator.clipboard) navigator.clipboard.writeText(this.id) }
  },
  render () {
    const label = this.name || this.id || ''
    if (!this.id) return h('span', label)
    return h(resolveComponent('a-tooltip'), { title: `${this.id} (click to copy)` }, () => h('span', { style: 'cursor: copy', onClick: this.copy }, label))
  }
}


export default {
  name: 'HyperVMigration',
  components: { IdName },
  data () {
    return {
      loading: false,
      saving: false,
      tab: 'sources',
      nodeOpen: false,
      nodeForm: {},
      sourceOpen: false,
      sourceForm: {},
      sources: [],
      nodes: [],
      inventoryRequest: 0,
      candidates: [],
      jobs: [],
      events: [],
      sourceId: undefined,
      inventoryNode: undefined,
      inventoryHost: undefined,
      includeArchived: false,
      selectedCandidate: null,
      planOpen: false,
      planResult: null,
      wizardStep: 0,
      stepLabels: ['Connect', 'Choose VM', 'Temporary storage', 'Disk files', 'Drivers and OS', 'CPU and memory', 'Network', 'Name and ID', 'Review'],
      jobOpen: false,
      jobRead: 0,
      activeJob: null,
      decision: null,
      decisionAnswer: null,
      ipHidden: undefined,
      ipSlot: undefined,
      confirmed: false,
      temporaryStorage: [],
      targetNodes: [],
      targetStorages: [],
      targetBridges: [],
      form: { nodeAccessId: undefined, targetNode: undefined, targetVmid: undefined, cpu: undefined, memoryMiB: undefined, cpuType: 'host', balloonMiB: 0, disks: [], nics: [], qgaEnabled: true, restoreIp: false, restartGuest: false },
      sourceColumns: [{ title: 'Source', dataIndex: 'name' }, { title: 'Seeds', key: 'seeds', customRender: ({ record }) => (record.seedHosts || []).join(', ') }, { title: 'Transport', dataIndex: 'transport' }, { title: 'TLS verified', dataIndex: 'tlsVerify' }, { title: 'Trust profile', dataIndex: 'trustProfile' }, { title: 'ID for vault setup', dataIndex: 'id' }, { title: 'Actions', key: 'actions' }],
      nodeColumns: [{ title: 'Target cluster', key: 'cluster' }, { title: 'SSH user', dataIndex: 'sshUser' }, { title: 'Engine SHA-256', dataIndex: 'engineSha256' }, { title: 'Pinned hosts', key: 'pinned' }, { title: 'Public key', dataIndex: 'publicKey' }, { title: 'authorized_keys line', dataIndex: 'authorizedKeysLine' }, { title: 'Readiness', dataIndex: 'readiness' }, { title: 'Actions', key: 'actions' }],
      candidateColumns: [{ title: 'Hyper-V VM', key: 'vm' }, { title: 'CPU', dataIndex: 'cpu' }, { title: 'Memory', dataIndex: 'memoryBytes' }, { title: 'CloudStack record', key: 'cloudstack' }, { title: 'Eligibility / blockers', key: 'eligibility' }, { title: 'Action', key: 'action' }],
      jobColumns: [{ title: 'Status', key: 'status' }, { title: 'Hyper-V VM', key: 'vm' }, { title: 'Source', dataIndex: 'sourceName' }, { title: 'Target host', key: 'host' }, { title: 'Target cluster', key: 'cluster' }, { title: 'Phase', dataIndex: 'phase' }, { title: 'Job', key: 'job' }, { title: 'Worker', dataIndex: 'workerStatus' }, { title: 'Decision', dataIndex: 'pendingDecision' }, { title: 'Actions', key: 'open' }],
      adapterColumns: [{ title: 'Adapter', dataIndex: 'kind' }, { title: 'ID', dataIndex: 'guid' }, { title: 'MAC', dataIndex: 'mac' }, { title: 'IPv4 addresses', dataIndex: 'addresses' }],
      diskReviewColumns: [{ title: 'Disk', dataIndex: 'sourceDiskId' }, { title: 'Tier', dataIndex: 'storageTier' }, { title: 'Target pool', key: 'pool' }, { title: 'Disk offering', key: 'offering' }, { title: 'Size', dataIndex: 'sizeBytes' }]
    }
  },
  computed: {
    inventoryHosts () { return this.pinnedHostsOf(this.inventoryNode) },
    wizardHosts () { return this.pinnedHostsOf(this.form.nodeAccessId) },
    stepHelp () { return ['Which saved source and target node are you using?', 'Check the VM identity before choosing storage.', 'The VM reads its original disks over SMB. Until the final copy, all new writes land here.', 'Check each source path. Only a verified pool and offering in the same tier can be selected.', 'If you are unsure whether a VirtIO driver is installed, leave it off.', 'How much CPU and memory should the VM have?', 'Check where each adapter connects and how the guest will get its address.', 'Choose an unused VM number. The resource pool is optional.', 'Review the dry run. Creating a job does not start cutover.'][this.wizardStep] },
    canCreateJob () { return Boolean(this.planResult?.digest) && this.form.disks.length > 0 && this.form.disks.every(d => d.storageTier && d.choice) && this.form.nics.every(n => n.targetBridge) }
  },
  mounted () { this.loadSources(); this.loadNodes(); this.loadJobs(); this.startPolling() },
  beforeUnmount () { this.stopPolling() },
  methods: {
    async api (name, args = {}) {
      const result = await callAPI(name, args)
      const data = result || {}
      const responseName = `${name.toLowerCase()}response`
      return data[responseName] || data
    },
    async run (fn) { this.loading = true; try { await fn() } catch (e) { this.$message.error('Request failed. Check your access and the saved configuration.') } finally { this.loading = false } },
    askYes (title) {
      return new Promise(resolve => this.$confirm({ title, okText: 'Yes', cancelText: 'No', autoFocusButton: 'cancel', onOk: () => resolve(true), onCancel: () => resolve(false) }))
    },
    editSource (row) { this.sourceForm = { id: row?.id, name: row?.name || '', clusterid: row?.clusterUuid || undefined, hosts: (row?.seedHosts || []).join(', '), transport: row?.transport || 'HTTPS', trustprofile: row?.trustProfile || '' }; this.sourceOpen = true },
    async saveSource () { await this.run(async () => { const { id, ...args } = this.sourceForm; if (id) args.id = id; args.hosts = args.hosts.split(',').map(host => host.trim()).join(','); await this.api(id ? 'updateHyperVMigrationSources' : 'addHyperVMigrationSources', args); this.sourceOpen = false; await this.loadSources() }) },
    async removeSource (row) { if (await this.askYes('Remove this source? Existing jobs keep their source record.')) await this.run(async () => { await this.api('deleteHyperVMigrationSources', { id: row.id }); await this.loadSources() }) },
    async loadSources () { await this.run(async () => { const r = await this.api('listHyperVMigrationSources'); this.sources = r.source || [] }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (await this.askYes('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? (updated.nodeaccess || updated) : n) }) },
    async loadNodes () { await this.run(async () => { const r = await this.api('listHyperVMigrationNodeAccess'); this.nodes = (r.nodeaccess || []) }) },
    async loadCandidates () {
      const source = this.sourceId
      const nodeaccessid = this.inventoryNode
      const hostid = this.inventoryHost
      if (!source || !nodeaccessid || !hostid) return
      const request = ++this.inventoryRequest
      this.candidates = []
      await this.run(async () => {
        const r = await this.api('listHyperVMigrationCandidates', { source, nodeaccessid, hostid })
        if (request === this.inventoryRequest && source === this.sourceId && nodeaccessid === this.inventoryNode && hostid === this.inventoryHost) {
          this.candidates = r.candidate || []
        }
      })
    },
    async loadJobs () { await this.run(async () => { const r = await this.api('listHyperVMigrationJobs', { includearchived: this.includeArchived }); this.jobs = (r.job || []) }) },
    async loadTab () { if (this.tab === 'sources') await this.loadSources(); if (this.tab === 'nodes') await this.loadNodes(); if (this.tab === 'jobs') await this.loadJobs() },
    statusColor (status) { return { 'In Progress': 'blue', Failed: 'red', Completed: 'green', 'Input Required': 'orange' }[status] },
    reviewName (id) { return this.planResult?.names?.[id] || (id === this.form.targetNode ? this.pinnedHostsOf(this.form.nodeAccessId).find(h => h.id === id)?.name : undefined) },
    pinnedHostsOf (accessId) { const n = this.nodes.find(item => item.id === accessId); return n?.pinnedHosts || (n?.pinnedHostnames || []).map(id => ({ id, name: id })) },
    resetTarget () { this.form.targetNode = undefined; this.form.targetVmid = undefined; this.planResult = null; this.temporaryStorage = []; this.form.tempStorage = undefined; for (const d of this.form.disks) d.choice = undefined; this.targetNodes = this.nodes.find(n => n.id === this.form.nodeAccessId)?.pinnedHostnames || []; this.targetStorages = []; this.targetBridges = [] },
    async loadTargets () { const nodeaccessid = this.form.nodeAccessId; const hostid = this.form.targetNode; this.form.tempStorage = undefined; this.targetStorages = []; this.temporaryStorage = []; this.planResult = null; for (const d of this.form.disks) d.choice = undefined; const r = await this.api('listHyperVMigrationTargets', { nodeaccessid, hostid }); if (nodeaccessid !== this.form.nodeAccessId || hostid !== this.form.targetNode) return; const data = r.target || r; this.form.targetVmid = data.recommendedVmid; this.temporaryStorage = data.temporaryStorage || []; this.targetStorages = data.storages || []; this.targetBridges = data.bridges || [] },
    storageChoices (disk) {
      return this.targetStorages.filter(pool => pool.tier === disk.storageTier && pool.storageId !== this.form.tempStorage && pool.freeBytes >= disk.sizeBytes)
        .flatMap(pool => (pool.offerings || []).filter(o => o.custom || o.bytes === disk.sizeBytes).map(o => ({ id: `${pool.uuid}/${o.uuid}`, storageId: pool.storageId, poolName: pool.name || pool.storageId, offeringUuid: o.uuid, offeringName: o.name || o.uuid })))
    },
    beginPlan (candidate) { this.selectedCandidate = candidate; this.wizardStep = 0; this.planResult = null; this.form = { targetName: candidate.name, nodeAccessId: this.inventoryNode, qgaEnabled: false, restoreIp: false, storageVirtio: false, networkVirtio: false, windowsReady: false, pathsConfirmed: false, balloon: false, sourceId: this.sourceId, sourceGuid: candidate.sourceGuid, cpu: candidate.cpu, memoryMiB: Math.ceil((candidate.memoryBytes || 0) / 1048576), disks: (candidate.disks || []).map(d => ({ ...d, storageTier: d.storageTier || null, targetStorage: null })), nics: (candidate.nics || []).map(n => ({ ...n })) }; this.resetTarget(); this.planOpen = true },
    async nextStep () { if (this.wizardStep === 0 && !this.form.targetNode) return; if (this.wizardStep === 7) { await this.reviewPlan(); return }; this.wizardStep++ },
    planParams (dryrun) {
      const f = this.form
      const fields = ['cpu', 'memoryMiB', 'balloon', 'os', 'targetName', 'targetVmid', 'tempStorage', 'qgaEnabled', 'restoreIp', 'networkVirtio', 'storageVirtio', 'windowsReady', 'pathsConfirmed', 'owner', 'offering', 'template']
      const answers = Object.fromEntries(fields.filter(k => f[k] !== undefined).map(k => [k, f[k]]))
      answers.resourcePool = f.resourcePool || null
      answers.diskChoices = Object.fromEntries(f.disks.map(d => [d.sourceDiskId, d.choice]))
      answers.networkChoices = Object.fromEntries(f.nics.map(n => [n.mac, n.networkUuid]))
      return { source: f.sourceId, sourcevmguid: f.sourceGuid, nodeaccessid: f.nodeAccessId, hostid: f.targetNode, answers: JSON.stringify(answers), dryrun, ...(dryrun ? {} : { digest: this.planResult.digest }) }
    },
    async reviewPlan () { this.planResult = null; this.saving = true; try { const r = await this.api('createHyperVMigrationJob', this.planParams(true)); this.planResult = r.plan || r; this.wizardStep = 8 } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false } },
    async createJob () { this.saving = true; try { const r = await this.api('createHyperVMigrationJob', this.planParams(false)); this.planOpen = false; this.planResult = null; await this.loadJobs(); const j = r.plan || r; if (j.id) await this.openJob(j) } catch (e) { this.planResult = null; this.planOpen = false; await this.loadJobs(); this.$message.error('The job was not confirmed. Check Jobs and History before doing anything else. Do not repeat the request.') } finally { this.saving = false } },
    async openJob (job) {
      this.activeJob = job
      this.decision = null
      this.events = []
      this.decisionAnswer = null
      this.ipHidden = undefined
      this.ipSlot = undefined
      this.confirmed = false
      this.jobOpen = true
      await this.loadJob()
    },
    async loadJob () {
      const id = this.activeJob?.id
      if (!id) return
      const serial = ++this.jobRead
      await this.run(async () => {
        const [j, d, h] = await Promise.all([this.api('listHyperVMigrationJobs', { id, includearchived: true }), this.api('getHyperVMigrationDecision', { job: id }).catch(() => ({})), this.api('listHyperVMigrationJobEvents', { job: id })])
        if (serial !== this.jobRead || !this.jobOpen || this.activeJob?.id !== id) return
        const job = (j.job || []).find(item => item.id === id)
        const decision = d.decision || d
        this.decision = job && decision.revision === job.revision && decision.name === job.pendingDecision ? decision : null
        this.decisionAnswer = this.decision?.choices?.includes('no') ? 'no' : null
        this.confirmed = false
        this.events = h.event || []
        if (job) this.activeJob = job
      })
    },
    adapterRows (kind) { return (this.decision?.reviewData || []).filter(r => r.kind === kind) },
    async submitDecision () { this.saving = true; try { await this.api('decideHyperVMigrationJob', { job: this.activeJob.id, decision: this.decision.name, answer: this.decisionAnswer, expectedrevision: this.activeJob.revision, ...(this.decision.name === 'ip_restore' && this.decisionAnswer === 'yes' ? { payload: JSON.stringify({ slot: this.ipSlot, source_guid: this.ipHidden }) } : {}) }); await this.loadJob() } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false } },
    async submitAlternative (alt) {
      if (!await this.askYes(`${alt.explanation} Authorize "${alt.name}" instead of "${this.decision.name}"?`)) return
      this.saving = true
      try { await this.api('decideHyperVMigrationJob', { job: this.activeJob.id, decision: alt.name, answer: 'yes', expectedrevision: this.activeJob.revision }); await this.loadJob() } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false }
    },
    async archiveJob () { const { id, revision } = this.activeJob; if (!await this.askYes('Archive this record only? This does not stop or change the migration.')) return; await this.api('archiveHyperVMigrationJob', { job: id, expectedrevision: revision, answer: 'yes' }); await this.loadJob(); await this.loadJobs() },
    async restoreJob () { const { id, revision } = this.activeJob; if (!await this.askYes('Restore this record to the job list? No guest action is taken.')) return; await this.api('restoreHyperVMigrationJob', { job: id, expectedrevision: revision, answer: 'yes' }); await this.loadJob(); await this.loadJobs() },
    startPolling () {
      this.stopPolling()
      this.pollTimer = setInterval(() => {
        if (this.loading || this.saving) return
        if (this.jobOpen && this.activeJob && !this.activeJob.archived) this.loadJob()
        else if (this.tab === 'jobs' && !this.jobOpen) this.loadJobs()
      }, 15000)
    },
    stopPolling () { if (this.pollTimer) clearInterval(this.pollTimer); this.pollTimer = null }
  }
}
</script>

<style scoped>
.disk-row { display: grid; grid-template-columns: minmax(130px, 1fr) minmax(180px, 1fr) minmax(220px, 1fr); gap: 10px; align-items: center; margin: 14px 0; }
</style>
