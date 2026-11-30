// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

import { shallowRef, defineAsyncComponent } from 'vue'
import { isAdmin } from '@/role'

const runLines = shallowRef(defineAsyncComponent(() => import('@/views/halopsa/billing/RunLinesTab.vue')))
const runSummary = shallowRef(defineAsyncComponent(() => import('@/views/halopsa/billing/RunSummaryTab.vue')))
const runHistory = shallowRef(defineAsyncComponent(() => import('@/views/halopsa/billing/RunHistoryTab.vue')))
const runConfirm = shallowRef(defineAsyncComponent(() => import('@/views/halopsa/billing/RunConfirm.vue')))
const details = shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue')))

// HaloPSA billing lane: child sections of the HaloPSA menu group. Owned by the billing lane.
export default [
  {
    name: 'halobillingrun',
    title: 'label.halopsa.billing.runs',
    icon: 'file-done-outlined',
    docHelp: '',
    permission: ['listHaloBillingRuns'],
    searchFilters: ['period', 'state'],
    columns: ['period', 'kind', 'state', 'mode', 'created', 'approved', 'applied'],
    details: ['id', 'period', 'serviceperiod', 'kind', 'state', 'mode', 'usagecompletethrough', 'supersedesrunid', 'created', 'approved', 'applied', 'error'],
    tabs: [
      { name: 'details', component: details },
      { name: 'halopsa.billing.summary', component: runSummary },
      { name: 'halopsa.billing.lines', component: runLines },
      { name: 'halopsa.history', component: runHistory }
    ],
    actions: [
      {
        api: 'createHaloBillingRun',
        icon: 'plus-outlined',
        label: 'label.halopsa.billing.run.create',
        message: 'message.halopsa.billing.run.create',
        listView: true,
        args: ['period', 'kind'],
        mapping: {
          kind: {
            options: ['monthly', 'correction']
          }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'approveHaloBillingRun',
        icon: 'check-circle-outlined',
        label: 'label.halopsa.billing.run.approve',
        dataView: true,
        popup: true,
        component: runConfirm,
        show: (record) => { return isAdmin() && record.state === 'preview' }
      },
      {
        api: 'applyHaloBillingRun',
        icon: 'cloud-upload-outlined',
        label: 'label.halopsa.billing.run.apply',
        dataView: true,
        popup: true,
        component: runConfirm,
        show: (record) => { return isAdmin() && record.kind === 'monthly' && (record.state === 'approved' || record.state === 'partially_applied') }
      },
      {
        api: 'cancelHaloBillingRun',
        icon: 'stop-outlined',
        label: 'label.halopsa.billing.run.cancel',
        message: 'message.halopsa.billing.run.cancel',
        dataView: true,
        show: (record) => { return isAdmin() && ['preview', 'approved', 'failed'].includes(record.state) }
      }
    ]
  },
  {
    name: 'haloskumap',
    title: 'label.halopsa.billing.sku',
    icon: 'tags-outlined',
    docHelp: '',
    permission: ['listHaloSkuMaps'],
    columns: ['name', 'haloitemid', 'model', { field: 'source', customTitle: 'halopsa.source' }, 'basis', 'rounding', 'enabled', 'validfrom', 'validto'],
    details: ['id', 'name', 'haloitemid', 'model', { field: 'source', customTitle: 'halopsa.source' }, 'filter', 'basis', 'minpervm', 'rounding', 'enabled', 'validfrom', 'validto'],
    tabs: [
      { name: 'details', component: details },
      { name: 'halopsa.history', component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/billing/SkuHistoryTab.vue'))) }
    ],
    actions: [
      {
        api: 'createHaloSkuMap',
        icon: 'plus-outlined',
        label: 'label.halopsa.billing.sku.create',
        message: 'message.halopsa.billing.sku.create',
        listView: true,
        args: ['name', 'haloitemid', 'model', 'source', 'basis', 'rounding', 'minpervm', 'filter', 'validfrom', 'enabled'],
        mapping: {
          model: { options: ['subscription', 'metered', 'priced'] },
          source: { options: ['VCPU', 'RAM_GB', 'VOLUME_GB', 'SPLA_VCPU', 'PUBLIC_IP', 'VPC', 'BACKUP_GB', 'VM_SNAPSHOT_GB', 'VOLUME_SNAPSHOT_GB', 'BANDWIDTH_GB', 'VM_COUNT', 'EXTERNAL'] },
          basis: { options: ['allocated', 'running'] },
          rounding: { options: ['ceil', 'round2'] }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'updateHaloSkuMap',
        icon: 'edit-outlined',
        label: 'label.halopsa.billing.sku.update',
        dataView: true,
        args: ['name', 'haloitemid', 'basis', 'rounding', 'minpervm', 'filter', 'enabled', 'validto'],
        mapping: {
          basis: { options: ['allocated', 'running'] },
          rounding: { options: ['ceil', 'round2'] }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'deleteHaloSkuMap',
        icon: 'delete-outlined',
        label: 'label.halopsa.billing.sku.delete',
        message: 'message.halopsa.billing.sku.delete',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'haloclaim',
    title: 'label.halopsa.billing.claims',
    icon: 'link-outlined',
    docHelp: '',
    permission: ['listHaloBillingLineClaims'],
    searchFilters: ['haloclientid'],
    columns: ['haloclientname', 'haloclientid', 'skuname', 'halorecurringinvoiceid', 'halolineid', 'claimed', 'released'],
    details: ['id', 'haloclientname', 'haloclientid', 'skuname', 'haloitemid', 'halorecurringinvoiceid', 'halolineid', 'claimed', 'released'],
    actions: [
      {
        api: 'claimHaloBillingLines',
        icon: 'plus-outlined',
        label: 'label.halopsa.billing.claim.create',
        message: 'message.halopsa.billing.claim.create',
        listView: true,
        args: ['haloclientid', 'skumapid', 'halorecurringinvoiceid', 'halolineid'],
        mapping: {
          skumapid: {
            api: 'listHaloSkuMaps'
          }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'releaseHaloBillingLineClaim',
        icon: 'disconnect-outlined',
        label: 'label.halopsa.billing.claim.release',
        message: 'message.halopsa.billing.claim.release',
        dataView: true,
        show: (record) => { return isAdmin() && !record.released }
      }
    ]
  },
  {
    name: 'halobillingquantity',
    title: 'label.halopsa.billing.quantities',
    icon: 'bar-chart-outlined',
    docHelp: '',
    permission: ['listHaloBillingQuantities'],
    searchFilters: ['haloclientid', 'period'],
    columns: ['haloclientname', 'haloclientid', 'skuname', 'model', 'quantity', 'period']
  }
]
