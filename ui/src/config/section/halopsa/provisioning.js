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

// HaloPSA provisioning lane: Halo sales order to deploy. Owned by the provisioning lane.
const ORDER_OPEN = ['WAITING_HALO_APPROVAL', 'NEEDS_INPUT', 'PLANNED', 'AWAITING_APPROVAL']

const catalogMapping = {
  kind: {
    options: ['vm', 'network', 'vpc', 'public_ip', 'volume']
  },
  zoneid: {
    api: 'listZones',
    params: { showicon: false }
  },
  serviceofferingid: {
    api: 'listServiceOfferings',
    params: { listall: true }
  },
  diskofferingid: {
    api: 'listDiskOfferings',
    params: { listall: true }
  },
  templateid: {
    api: 'listTemplates',
    params: { templatefilter: 'all', listall: true }
  },
  networkofferingid: {
    api: 'listNetworkOfferings',
    params: { listall: true }
  }
}

export default [
  {
    name: 'haloorder',
    title: 'label.halopsa.provisioning.orders',
    icon: 'shopping-cart-outlined',
    docHelp: '',
    permission: ['listHaloOrders'],
    searchFilters: ['state'],
    columns: ['halosalesorderid', 'haloclientid', 'state', 'statusnote', 'planrevision', 'approved', 'updated'],
    details: ['id', 'halosalesorderid', 'haloquoteid', 'haloclientid', 'state', 'statusnote', 'planrevision', 'approved', 'approvedby', 'approvedat', 'haloticketid', 'failurereason',
      'executionmode', 'created', 'updated'],
    tabs: [
      {
        name: 'details',
        component: shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue')))
      },
      {
        name: 'halopsa.provisioning.plan',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/provisioning/OrderPlanTab.vue'))),
        show: () => { return isAdmin() }
      },
      {
        name: 'halopsa.history',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/provisioning/OrderHistoryTab.vue'))),
        show: () => { return isAdmin() }
      }
    ],
    actions: [
      {
        api: 'updateHaloOrderPlan',
        icon: 'edit-outlined',
        label: 'label.halopsa.provisioning.plan.update',
        dataView: true,
        popup: true,
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/provisioning/UpdateOrderPlan.vue'))),
        show: (record) => { return isAdmin() && ORDER_OPEN.includes(record.state) }
      },
      {
        api: 'approveHaloOrder',
        icon: 'check-circle-outlined',
        label: 'label.halopsa.provisioning.approve',
        dataView: true,
        popup: true,
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/provisioning/ApproveOrder.vue'))),
        show: (record) => { return isAdmin() && (record.state === 'AWAITING_APPROVAL' || record.state === 'PLANNED') }
      },
      {
        api: 'retryHaloOrderStep',
        icon: 'reload-outlined',
        label: 'label.halopsa.provisioning.retry',
        message: 'message.halopsa.provisioning.retry',
        dataView: true,
        args: ['stepid'],
        show: (record) => { return isAdmin() && record.state === 'FAILED' }
      },
      {
        api: 'rollbackHaloOrder',
        icon: 'rollback-outlined',
        label: 'label.halopsa.provisioning.rollback',
        message: 'message.halopsa.provisioning.rollback',
        dataView: true,
        show: (record) => { return isAdmin() && record.state === 'FAILED' }
      },
      {
        api: 'cancelHaloOrder',
        icon: 'close-circle-outlined',
        label: 'label.halopsa.provisioning.cancel',
        message: 'message.halopsa.provisioning.cancel',
        dataView: true,
        show: (record) => { return isAdmin() && ORDER_OPEN.includes(record.state) }
      }
    ]
  },
  {
    name: 'haloordercatalog',
    title: 'label.halopsa.provisioning.catalog',
    icon: 'appstore-outlined',
    docHelp: '',
    permission: ['listHaloOrderCatalog'],
    columns: ['haloitemid', 'kind', 'zoneid', 'serviceofferingid', 'templateid', 'networkofferingid', 'enabled'],
    details: ['id', 'haloitemid', 'kind', 'zoneid', 'serviceofferingid', 'diskofferingid', 'templateid', 'networkofferingid', 'vpcofferingid', 'defaults', 'enabled', 'warnings'],
    actions: [
      {
        api: 'createHaloOrderCatalogItem',
        icon: 'plus-outlined',
        label: 'label.halopsa.provisioning.catalog.create',
        message: 'message.halopsa.provisioning.catalog.create',
        listView: true,
        args: ['haloitemid', 'kind', 'zoneid', 'serviceofferingid', 'diskofferingid', 'templateid', 'networkofferingid', 'defaults', 'enabled'],
        mapping: catalogMapping,
        show: () => { return isAdmin() }
      },
      {
        api: 'updateHaloOrderCatalogItem',
        icon: 'edit-outlined',
        label: 'label.halopsa.provisioning.catalog.update',
        dataView: true,
        args: ['kind', 'zoneid', 'serviceofferingid', 'diskofferingid', 'templateid', 'networkofferingid', 'defaults', 'enabled'],
        mapping: catalogMapping,
        show: () => { return isAdmin() }
      },
      {
        api: 'deleteHaloOrderCatalogItem',
        icon: 'delete-outlined',
        label: 'label.halopsa.provisioning.catalog.delete',
        message: 'message.halopsa.provisioning.catalog.delete',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  }
]
