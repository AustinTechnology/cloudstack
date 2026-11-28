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
          <a-modal v-model:open="sourceOpen" title="Save a Hyper-V source" ok-text="Save source" @ok="saveSource">
            <p>Enter only hosts that may receive this source’s service account. Set the password in OpenBao, not here.</p>
            <a-form-item label="Name"><a-input v-model:value="sourceForm.name" /></a-form-item>
            <a-form-item label="Enrolled hosts (comma-separated)"><a-input v-model:value="sourceForm.hosts" /></a-form-item>
            <a-form-item label="Authentication"><a-select v-model:value="sourceForm.transport" :options="[{ value: 'NTLM' }, { value: 'KERBEROS' }]" /></a-form-item>
            <a-form-item label="TLS trust profile"><a-input v-model:value="sourceForm.trustprofile" /></a-form-item>
          </a-modal>
        </a-tab-pane>
        <a-tab-pane key="nodes" tab="Node access">
          <a-space><a-space><a-space><a-space><a-space><a-button @click="loadNodes">Refresh</a-button><a-button @click="editNode(null)">Add node access</a-button></a-space><a-button @click="editNode(null)">Add node access</a-button></a-space><a-button @click="editNode(null)">Add node access</a-button></a-space><a-button @click="editNode(null)">Add node access</a-button></a-space><a-button @click="editNode(null)">Add node access</a-button></a-space>
          <a-table row-key="id" :data-source="nodes" :columns="nodeColumns" :pagination="false">
            <template #bodyCell="{ column, record }"><a-space v-if="column.key === 'actions'"><a-button @click="testNode(record)">Test</a-button><a-button @click="editNode(record)">Edit</a-button><a-button danger @click="removeNode(record)">Remove</a-button></a-space></template>
          </a-table>
          <a-modal v-model:open="nodeOpen" title="Set up access to the target nodes" ok-text="Save" @ok="saveNode">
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
            <a-select v-model:value="sourceId" style="min-width: 260px" placeholder="Choose Hyper-V source" @change="loadCandidates">
              <a-select-option v-for="item in sources" :key="item.id" :value="item.id">{{ item.name }}</a-select-option>
            </a-select>
            <a-button :disabled="!sourceId" @click="loadCandidates">Inventory</a-button>
          </a-space>
          <a-table row-key="sourceGuid" :data-source="candidates" :columns="candidateColumns" :pagination="false">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'eligibility'"><a-tag :color="record.eligible ? 'green' : 'red'">{{ record.eligible ? 'Eligible' : 'Blocked' }}</a-tag><div v-for="reason in record.blockers" :key="reason">{{ reason }}</div></template>
              <template v-else-if="column.key === 'cloudstack'"><span v-if="record.inCloudStack">Managed · {{ record.owner || record.cloudStackVmId }}</span><span v-else>Unmanaged</span></template>
              <template v-else-if="column.key === 'action'"><a-button type="primary" :disabled="!record.eligible" @click="beginPlan(record)">Plan migration</a-button></template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="jobs" tab="Jobs">
          <a-space><a-checkbox v-model:checked="includeArchived" @change="loadJobs">Show archived</a-checkbox><a-button @click="loadJobs">Refresh</a-button></a-space>
          <a-table row-key="id" :data-source="jobs" :columns="jobColumns" :pagination="false" @row-click="(_, row) => openJob(row)">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'open'"><a-button @click="openJob(record)">Details / History</a-button></template>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <a-modal
v-model:open="planOpen"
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
        <a-form-item label="Proxmox target cluster"><a-select v-model:value="form.nodeAccessId" @change="loadTargets"><a-select-option v-for="n in nodes" :key="n.id" :value="n.id">{{ n.name }}</a-select-option></a-select></a-form-item>
      </template>
      <template v-else-if="wizardStep === 1">
        <a-form-item label="Target node"><a-select v-model:value="form.targetNode"><a-select-option v-for="n in targetNodes" :key="n.name" :value="n.name">{{ n.name }}</a-select-option></a-select></a-form-item>
      </template>
      <template v-else-if="wizardStep === 2">
        <a-form-item label="VMID"><a-input-number v-model:value="form.targetVmid" :min="100" /></a-form-item>
      </template>
      <template v-else-if="wizardStep === 3">
        <a-form-item label="vCPU"><a-input-number v-model:value="form.cpu" :min="1" /></a-form-item>
        <a-alert v-if="form.cpu < selectedCandidate.cpu" type="warning" message="This is fewer processors than the source has." />
      </template>
      <template v-else-if="wizardStep === 4">
        <a-form-item label="Memory (MiB)"><a-input-number v-model:value="form.memoryMiB" :min="128" /></a-form-item>
        <a-form-item label="CPU type"><a-input v-model:value="form.cpuType" /></a-form-item>
        <a-form-item label="Ballooning (MiB; 0 disables)"><a-input-number v-model:value="form.balloonMiB" :min="0" /></a-form-item>
      </template>
      <template v-else-if="wizardStep === 5">
        <a-alert type="warning" show-icon message="The source tags determine the tier. If a disk has no single tier, fix its tags before continuing." />
        <div v-for="disk in form.disks" :key="disk.sourceDiskId" class="disk-row">
          <strong>{{ disk.label }}</strong> ({{ disk.sizeBytes }} bytes)
          <span>{{ disk.storageTier || 'Blocked: no single source tier' }}</span>
          <a-select v-model:value="disk.targetStorage" placeholder="Select eligible target pool"><a-select-option v-for="pool in storageChoices(disk)" :key="pool.uuid" :value="pool.uuid">{{ pool.name }} · {{ pool.tier }}</a-select-option></a-select>
          <a-alert v-if="!disk.storageTier || !disk.targetStorage" type="error" message="Disk tier and target pool are required" />
        </div>
      </template>
      <template v-else-if="wizardStep === 6">
        <div v-for="(nic, index) in form.nics" :key="nic.mac || index" class="disk-row">
          <strong>{{ nic.label || `NIC ${index + 1}` }}</strong> · MAC {{ nic.mac }} · IP {{ nic.ip || '—' }}
          <a-select v-model:value="nic.targetBridge" placeholder="Target bridge"><a-select-option v-for="bridge in targetBridges" :key="bridge" :value="bridge">{{ bridge }}</a-select-option></a-select>
          <a-input v-model:value="nic.vlan" placeholder="VLAN (optional)" />
        </div>
      </template>
      <template v-else-if="wizardStep === 7">
        <a-form-item label="QGA enabled"><a-switch v-model:checked="form.qgaEnabled" /></a-form-item>
        <a-form-item label="Restore Windows IP configuration"><a-switch v-model:checked="form.restoreIp" /></a-form-item>
        <a-form-item label="Guest restart after IP restoration"><a-switch v-model:checked="form.restartGuest" /></a-form-item>
        <a-alert type="warning" show-icon message="Cutover, finalize, rollback, restart and cleanup require separate explicit confirmations. Safety decisions default to No." />
      </template>
      <template v-else>
        <a-descriptions bordered size="small" :column="2">
          <a-descriptions-item label="Source VM">{{ selectedCandidate?.name }} ({{ selectedCandidate?.sourceGuid }})</a-descriptions-item>
          <a-descriptions-item label="CloudStack state">{{ selectedCandidate?.inCloudStack ? `Managed · ${selectedCandidate.owner}` : 'Unmanaged; adoption required' }}</a-descriptions-item>
          <a-descriptions-item label="Target">{{ form.targetNode }} / VMID {{ form.targetVmid }}</a-descriptions-item>
          <a-descriptions-item label="Sizing">{{ form.cpu }} vCPU · {{ form.memoryMiB }} MiB · {{ form.cpuType }}</a-descriptions-item>
        </a-descriptions>
        <a-table row-key="sourceDiskId" :data-source="form.disks" :columns="diskReviewColumns" :pagination="false" />
        <a-alert v-if="planResult" type="info" show-icon message="Engine dry-run review" :description="JSON.stringify(planResult.review || planResult, null, 2)" />
      </template>
      <template #footer>
        <a-button @click="planOpen = false">Cancel</a-button>
        <a-button v-if="wizardStep > 0" @click="wizardStep--">Back</a-button>
        <a-button v-if="wizardStep < 8" type="primary" @click="nextStep">Next</a-button>
        <a-button v-else type="primary" :loading="saving" :disabled="!canCreateJob" @click="createJob">Create migration job</a-button>
      </template>
    </a-modal>

    <a-drawer v-model:open="jobOpen" :title="`Migration job ${activeJob?.id || ''}`" width="720">
      <template v-if="activeJob">
        <a-descriptions bordered size="small" :column="1">
          <a-descriptions-item label="Phase">{{ activeJob.phaseLabel || activeJob.phase }}</a-descriptions-item>
          <a-descriptions-item label="Source">{{ activeJob.sourceName }} · {{ activeJob.sourceGuid }}</a-descriptions-item>
          <a-descriptions-item label="Target">{{ activeJob.targetNode }} / VMID {{ activeJob.targetVmid }}</a-descriptions-item>
          <a-descriptions-item label="Revision">{{ activeJob.revision }}</a-descriptions-item>
        </a-descriptions>
        <a-alert v-if="activeJob.pendingDecision" type="warning" show-icon :message="decision?.explanation || `Decision required: ${activeJob.pendingDecision}`" />
        <a-card v-if="decision" title="Next decision" style="margin-top: 12px">
          <p>{{ decision.explanation }}</p>
          <a-radio-group v-model:value="decisionAnswer"><a-radio v-for="choice in decision.choices" :key="choice" :value="choice">{{ choice }}</a-radio></a-radio-group>
          <a-alert v-if="decision.requiresConfirmation" type="error" show-icon message="This action changes guest or CloudStack state. Review the details and explicitly confirm." style="margin-top: 12px" />
          <a-checkbox v-if="decision.requiresConfirmation" v-model:checked="confirmed">I have reviewed the impact and authorize this specific action</a-checkbox>
          <a-button type="primary" :disabled="!decisionAnswer || (decision.requiresConfirmation && !confirmed)" :loading="saving" @click="submitDecision">Submit decision</a-button>
        </a-card>
        <a-divider>History</a-divider>
        <a-timeline><a-timeline-item v-for="event in events" :key="event.id"><b>{{ event.type }}</b> · {{ event.description }} <small>{{ event.created }} — {{ event.username }}</small></a-timeline-item></a-timeline>
        <a-space><a-button @click="loadJob">Refresh</a-button><a-button v-if="!activeJob.archived" danger @click="archiveJob">Archive (record only)</a-button><a-button v-else @click="restoreJob">Restore from archive</a-button></a-space>
      </template>
    </a-drawer>
  </a-spin>
</template>

<script>
import { callAPI } from '@/api'


export default {
  name: 'HyperVMigration',
  data () {
    return {
      loading: false,
      saving: false,
      tab: 'sources',
      nodeOpen: false,
      nodeForm: {},
      nodeOpen: false,
      nodeForm: {},
      nodeOpen: false,
      nodeForm: {},
      nodeOpen: false,
      nodeForm: {},
      nodeOpen: false,
      nodeForm: {},
      sourceOpen: false,
      sourceForm: {},
      sources: [],
      nodes: [],
      candidates: [],
      jobs: [],
      events: [],
      sourceId: undefined,
      includeArchived: false,
      selectedCandidate: null,
      planOpen: false,
      planResult: null,
      wizardStep: 0,
      stepLabels: ['Cluster', 'Node', 'VM number', 'Processors', 'Memory', 'Disks', 'Network', 'Guest', 'Review'],
      jobOpen: false,
      activeJob: null,
      decision: null,
      decisionAnswer: null,
      confirmed: false,
      targetNodes: [],
      targetStorages: [],
      targetBridges: [],
      form: { nodeAccessId: undefined, targetNode: undefined, targetVmid: undefined, cpu: undefined, memoryMiB: undefined, cpuType: 'host', balloonMiB: 0, disks: [], nics: [], qgaEnabled: true, restoreIp: false, restartGuest: false },
      sourceColumns: [{ title: 'Source', dataIndex: 'name' }, { title: 'Seeds', key: 'seeds', customRender: ({ record }) => (record.seedHosts || []).join(', ') }, { title: 'Transport', dataIndex: 'transport' }, { title: 'TLS verified', dataIndex: 'tlsVerify' }, { title: 'Trust profile', dataIndex: 'trustProfile' }, { title: 'ID for vault setup', dataIndex: 'id' }, { title: 'Actions', key: 'actions' }],
      nodeColumns: [{ title: 'Target cluster', dataIndex: 'name' }, { title: 'SSH user', dataIndex: 'sshUser' }, { title: 'Engine SHA-256', dataIndex: 'engineSha256' }, { title: 'Pinned hosts', key: 'pinned', customRender: ({ record }) => (record.pinnedHostnames || []).join(', ') }, { title: 'Public key', dataIndex: 'publicKey' }, { title: 'authorized_keys line', dataIndex: 'authorizedKeysLine' }, { title: 'Readiness', dataIndex: 'readiness' }, { title: 'Actions', key: 'actions' }, { title: 'Actions', key: 'actions' }, { title: 'Actions', key: 'actions' }, { title: 'Actions', key: 'actions' }, { title: 'Actions', key: 'actions' }],
      candidateColumns: [{ title: 'VM', dataIndex: 'name' }, { title: 'Source GUID', dataIndex: 'sourceGuid' }, { title: 'CPU', dataIndex: 'cpu' }, { title: 'Memory', dataIndex: 'memoryBytes' }, { title: 'CloudStack record', key: 'cloudstack' }, { title: 'Eligibility / blockers', key: 'eligibility' }, { title: 'Action', key: 'action' }],
      jobColumns: [{ title: 'Created job', dataIndex: 'id' }, { title: 'Source', dataIndex: 'sourceName' }, { title: 'Target', dataIndex: 'targetNode' }, { title: 'Phase', dataIndex: 'phase' }, { title: 'Decision', dataIndex: 'pendingDecision' }, { title: 'Actions', key: 'open' }],
      diskReviewColumns: [{ title: 'Disk', dataIndex: 'label' }, { title: 'Tier', dataIndex: 'storageTier' }, { title: 'Target pool', dataIndex: 'targetStorage' }, { title: 'Size', dataIndex: 'sizeBytes' }]
    }
  },
  computed: {
    stepHelp () { return ['Which Proxmox cluster will run this VM?', 'Choose a node whose SSH host key you have checked.', 'Choose an unused VM number on the target.', 'How many processors should the VM have?', 'How much memory should the VM have?', 'Choose a pool that matches the source disk tier. Ambiguous matches require an explicit selection; no automatic downgrade is permitted.', 'Review each NIC and map its original MAC and IP to an explicit target bridge/VLAN.', 'Choose QGA/IP restoration and restart behavior. Every operational action later requires a new confirmation.', 'Inspect the dry-run review, blockers and warnings. Creating a job only persists the plan; it does not begin cutover.'][this.wizardStep] },
    canCreateJob () { return this.planResult?.eligibility?.eligible === true && this.form.disks.length > 0 && this.form.disks.every(d => d.storageTier && d.targetStorage) && this.form.nics.every(n => n.targetBridge) && this.nodes.some(n => n.id === this.form.nodeAccessId && n.tested && n.readiness === 'Ready') }
  },
  mounted () { this.loadSources(); this.loadNodes(); this.loadJobs() },
  beforeUnmount () { this.stopPolling() },
  methods: {
    async api (name, args = {}) {
      const result = await callAPI(name, args)
      const data = result || {}
      const responseName = `${name.toLowerCase()}response`
      return data[responseName] || data
    },
    async run (fn) { this.loading = true; try { await fn() } catch (e) { this.$message.error('Request failed. Check your access and the saved configuration.') } finally { this.loading = false } },
    editSource (row) { this.sourceForm = { id: row?.id, name: row?.name || '', hosts: (row?.seedHosts || []).join(', '), transport: row?.transport || 'NTLM', trustprofile: row?.trustProfile || '' }; this.sourceOpen = true },
    async saveSource () { await this.run(async () => { const { id, ...args } = this.sourceForm; if (id) args.id = id; args.hosts = args.hosts.split(',').map(host => host.trim()).join(','); await this.api(id ? 'updateHyperVMigrationSources' : 'addHyperVMigrationSources', args); this.sourceOpen = false; await this.loadSources() }) },
    async removeSource (row) { if (window.confirm('Remove this source? Existing jobs keep their source record.')) await this.run(async () => { await this.api('deleteHyperVMigrationSources', { id: row.id }); await this.loadSources() }) },
    async loadSources () { await this.run(async () => { const r = await this.api('listHyperVMigrationSources'); this.sources = r.source || [] }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (window.confirm('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? updated.nodeaccess : n) }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (window.confirm('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? updated.nodeaccess : n) }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (window.confirm('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? updated.nodeaccess : n) }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (window.confirm('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? updated.nodeaccess : n) }) },
    editNode (row) { this.nodeForm = { id: row?.id, cluster: row?.clusterUuid || '', sshuser: row?.sshUser || 'root', enginesha256: row?.engineSha256 || '', publickey: row?.publicKey || '', hostpins: '', managementips: '' }; this.nodeOpen = true },
    async saveNode () { await this.run(async () => { const args = { ...this.nodeForm }; await this.api(args.id ? 'updateHyperVMigrationNodeAccess' : 'addHyperVMigrationNodeAccess', args); this.nodeOpen = false; await this.loadNodes() }) },
    async removeNode (row) { if (window.confirm('Remove access to this cluster?')) await this.run(async () => { await this.api('deleteHyperVMigrationNodeAccess', { id: row.id }); await this.loadNodes() }) },
    async testNode (row) { await this.run(async () => { const updated = await this.api('testHyperVMigrationNodeAccess', { id: row.id }); this.nodes = this.nodes.map(n => n.id === row.id ? updated.nodeaccess : n) }) },
    async loadNodes () { await this.run(async () => { const r = await this.api('listHyperVMigrationNodeAccess'); this.nodes = (r.nodeaccess || []) }) },
    async loadCandidates () { if (!this.sourceId) return; await this.run(async () => { const r = await this.api('listHyperVMigrationCandidates', { source: this.sourceId }); this.candidates = (r.candidate || []) }) },
    async loadJobs () { await this.run(async () => { const r = await this.api('listHyperVMigrationJobs', { includearchived: this.includeArchived }); this.jobs = (r.job || []) }) },
    async loadTab () { if (this.tab === 'sources') await this.loadSources(); if (this.tab === 'nodes') await this.loadNodes(); if (this.tab === 'jobs') await this.loadJobs() },
    async loadTargets () { const r = await this.api('listHyperVMigrationTargets', { nodeaccessid: this.form.nodeAccessId }); const data = r; this.targetNodes = data.nodes || []; this.targetStorages = data.storages || []; this.targetBridges = data.bridges || [] },
    storageChoices (disk) { return this.targetStorages.filter(pool => pool.tier === disk.storageTier && pool.eligible) },
    beginPlan (candidate) { this.selectedCandidate = candidate; this.wizardStep = 0; this.planResult = null; this.form = { ...this.form, sourceId: this.sourceId, sourceGuid: candidate.sourceGuid, cpu: candidate.cpu, memoryMiB: Math.ceil((candidate.memoryBytes || 0) / 1048576), disks: (candidate.disks || []).map(d => ({ ...d, storageTier: d.storageTier || null, targetStorage: null })), nics: (candidate.nics || []).map(n => ({ ...n })) }; this.planOpen = true },
    async nextStep () { if (this.wizardStep === 0) await this.loadTargets(); if (this.wizardStep === 7) { await this.reviewPlan(); return }; this.wizardStep++ },
    async reviewPlan () { this.saving = true; try { const r = await this.api('createHyperVMigrationJob', { source: this.sourceId, sourcevmguid: this.selectedCandidate.sourceGuid, nodeaccessid: this.form.nodeAccessId, targetnode: this.form.targetNode, targetvmid: this.form.targetVmid, answers: JSON.stringify(this.form), dryrun: true }); this.planResult = r; this.wizardStep = 8 } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false } },
    async createJob () { this.saving = true; try { const r = await this.api('createHyperVMigrationJob', { source: this.sourceId, sourcevmguid: this.selectedCandidate.sourceGuid, nodeaccessid: this.form.nodeAccessId, targetnode: this.form.targetNode, targetvmid: this.form.targetVmid, answers: JSON.stringify(this.form), dryrun: false }); this.planOpen = false; await this.loadJobs(); const j = r; if (j.id) await this.openJob(j) } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false } },
    async openJob (job) { this.activeJob = job; this.jobOpen = true; await this.loadJob(); this.startPolling() },
    async loadJob () { if (!this.activeJob?.id) return; await this.run(async () => { const [j, d, h] = await Promise.all([this.api('listHyperVMigrationJobs', { id: this.activeJob.id, includearchived: true }), this.api('getHyperVMigrationDecision', { job: this.activeJob.id }), this.api('listHyperVMigrationJobEvents', { job: this.activeJob.id })]); this.activeJob = (j.job || [])[0] || this.activeJob; this.decision = d.decision || null; this.events = (h.event || []); this.decisionAnswer = this.decision?.choices?.includes('no') ? 'no' : null; this.confirmed = false }) },
    async submitDecision () { this.saving = true; try { await this.api('decideHyperVMigrationJob', { job: this.activeJob.id, decision: this.decision.name, answer: this.decisionAnswer, payload: '{}', expectedrevision: this.activeJob.revision }); await this.loadJob() } catch (e) { this.$message.error('Request failed. Refresh the job or plan before trying again.') } finally { this.saving = false } },
    async archiveJob () { if (!window.confirm('Archive this record only? This does not stop or change the migration.')) return; await this.api('archiveHyperVMigrationJob', { job: this.activeJob.id, expectedrevision: this.activeJob.revision, answer: 'yes' }); await this.loadJob(); await this.loadJobs() },
    async restoreJob () { if (!window.confirm('Restore this record to the job list? No guest action is taken.')) return; await this.api('restoreHyperVMigrationJob', { job: this.activeJob.id, expectedrevision: this.activeJob.revision, answer: 'yes' }); await this.loadJob(); await this.loadJobs() },
    startPolling () { this.stopPolling(); this.pollTimer = setInterval(() => { if (this.jobOpen && this.activeJob && !this.activeJob.archived) this.loadJob() }, 15000) },
    stopPolling () { if (this.pollTimer) clearInterval(this.pollTimer); this.pollTimer = null }
  }
}
</script>

<style scoped>
.disk-row { display: grid; grid-template-columns: minmax(130px, 1fr) minmax(180px, 1fr) minmax(220px, 1fr); gap: 10px; align-items: center; margin: 14px 0; }
</style>
