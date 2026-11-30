// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

import Migration from '@/views/tools/hypervmigration/index.vue'

jest.mock('@/api', () => ({ callAPI: jest.fn() }))

function component () {
  const vm = { ...Migration.data(), ...Migration.methods, $message: { error: jest.fn() } }
  return vm
}

test('wizard sends picks, not reported tiers, credentials or caller endpoints; create carries the receipt', () => {
  const vm = component()
  vm.form = {
    sourceId: 'source',
    sourceGuid: 'vm',
    nodeAccessId: 'access',
    targetNode: 'host',
    disks: [{ sourceDiskId: 'SCSI:0:0', storageTier: 'spoof', choice: 'pool/offering' }],
    nics: [{ mac: '00155d010203', networkUuid: 'network' }],
    hosts: ['bad.test'],
    password: 'fixture-only-secret'
  }
  vm.planResult = { digest: 'reviewed' }
  expect(vm.stepLabels).toHaveLength(9)
  expect(vm.planParams(true)).not.toHaveProperty('digest')
  const submit = vm.planParams(false)
  expect(submit.digest).toBe('reviewed')
  expect(JSON.parse(submit.answers)).toEqual({ diskChoices: { 'SCSI:0:0': 'pool/offering' }, networkChoices: { '00155d010203': 'network' }, resourcePool: null })
})

test('decision defaults to No and is hidden when the revision changes', async () => {
  const vm = component()
  let revision = 4
  vm.jobOpen = true
  vm.activeJob = { id: 'job' }
  vm.api = async name => ({
    listHyperVMigrationJobs: { job: [{ id: 'job', revision, pendingDecision: 'prepare' }] },
    listHyperVMigrationJobEvents: { event: [] },
    getHyperVMigrationDecision: { decision: { name: 'prepare', revision: 4, choices: ['no', 'yes'], guardReady: false } }
  }[name])
  await vm.loadJob()
  expect(vm.decisionAnswer).toBe('no')
  expect(vm.confirmed).toBe(false)
  revision++
  await vm.loadJob()
  expect(vm.decision).toBeNull()
  expect(vm.decisionAnswer).toBeNull()
})
