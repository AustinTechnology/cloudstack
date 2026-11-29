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

const ruleArgs = ['name', 'priorityorder', 'source', 'matchjson', 'clientresolution', 'tickettypeid', 'slaid', 'priorityid', 'team', 'customervisible', 'recoveryjson',
  'autoresolve', 'resolvestatusid', 'correlatewindow', 'reoccurnoteinterval', 'enabled', 'note']

const ruleMapping = {
  source: { options: ['alert', 'event', 'vm_state', 'plugin'] },
  clientresolution: { options: ['resource', 'domain', 'internal'] }
}

export default [
  {
    name: 'halotickets',
    title: 'label.halopsa.tickets',
    icon: 'customer-service-outlined',
    docHelp: '',
    permission: ['listHaloTickets'],
    filters: ['open', 'closed', 'all'],
    columns: ['id', 'summary', 'status', 'tickettype', 'created', 'lastupdate', 'resourceid'],
    details: ['id', 'summary', 'details', 'status', 'tickettype', 'haloclientid', 'created', 'lastupdate', 'resourceid', 'origin'],
    tabs: [
      {
        name: 'details',
        component: shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue')))
      },
      {
        name: 'halopsa.tickets.conversation',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/tickets/TicketConversationTab.vue')))
      },
      {
        name: 'halopsa.history',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/tickets/TicketHistoryTab.vue')))
      }
    ],
    actions: [
      {
        api: 'createHaloTicket',
        icon: 'plus-outlined',
        label: 'label.halopsa.tickets.create',
        message: 'message.halopsa.tickets.create',
        listView: true,
        args: (record, store) => {
          const fields = ['summary', 'details', 'tickettypeid', 'resourceid']
          if (store.userInfo.roletype === 'Admin') {
            fields.push('haloclientid')
          }
          return fields
        },
        mapping: {
          tickettypeid: {
            api: 'listHaloTicketTypes'
          },
          resourceid: {
            api: 'listVirtualMachines',
            params: { listall: true, details: 'min' }
          }
        }
      }
    ]
  },
  {
    name: 'haloalertrule',
    title: 'label.halopsa.tickets.rules',
    icon: 'alert-outlined',
    docHelp: '',
    permission: ['listHaloAlertRules'],
    columns: ['name', 'priorityorder', 'source', 'clientresolution', 'tickettypeid', 'customervisible', 'autoresolve', 'enabled'],
    details: ['id', 'name', 'priorityorder', 'source', 'matchjson', 'clientresolution', 'tickettypeid', 'slaid', 'priorityid', 'team', 'customervisible', 'recoveryjson',
      'autoresolve', 'resolvestatusid', 'correlatewindow', 'reoccurnoteinterval', 'enabled', 'note', 'compileerror'],
    actions: [
      {
        api: 'createHaloAlertRule',
        icon: 'plus-outlined',
        label: 'label.halopsa.tickets.rule.create',
        listView: true,
        args: ruleArgs,
        mapping: ruleMapping,
        show: () => { return isAdmin() }
      },
      {
        api: 'updateHaloAlertRule',
        icon: 'edit-outlined',
        label: 'label.halopsa.tickets.rule.update',
        dataView: true,
        args: ruleArgs,
        mapping: ruleMapping,
        show: () => { return isAdmin() }
      },
      {
        api: 'deleteHaloAlertRule',
        icon: 'delete-outlined',
        label: 'label.halopsa.tickets.rule.delete',
        message: 'message.halopsa.tickets.rule.delete',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'halomaintenance',
    title: 'label.halopsa.tickets.maintenance',
    icon: 'tool-outlined',
    docHelp: '',
    permission: ['listHaloMaintenanceWindows'],
    columns: ['scope', 'scopeid', 'starts', 'ends', 'reason', 'active'],
    details: ['id', 'scope', 'scopeid', 'starts', 'ends', 'reason', 'active'],
    actions: [
      {
        api: 'createHaloMaintenanceWindow',
        icon: 'plus-outlined',
        label: 'label.halopsa.tickets.maintenance.create',
        message: 'message.halopsa.tickets.maintenance.create',
        listView: true,
        args: ['scope', 'scopeid', 'starts', 'ends', 'reason'],
        mapping: {
          scope: { options: ['global', 'zone', 'pod', 'cluster', 'host', 'domain', 'resource'] }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'deleteHaloMaintenanceWindow',
        icon: 'delete-outlined',
        label: 'label.halopsa.tickets.maintenance.delete',
        message: 'message.halopsa.tickets.maintenance.delete',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'haloticketlink',
    title: 'label.halopsa.tickets.links',
    icon: 'link-outlined',
    docHelp: '',
    permission: ['listHaloTicketLinks'],
    filters: ['open', 'resolved_by_plugin', 'closed_in_halo', 'expired'],
    columns: ['haloticketid', 'haloclientid', 'rule', 'origin', 'state', 'occurrencecount', 'summary', 'lastseen'],
    details: ['id', 'dedupekey', 'haloticketid', 'haloclientid', 'rule', 'origin', 'resourcetype', 'resourceid', 'customervisible', 'summary', 'state', 'occurrencecount',
      'firstseen', 'lastseen', 'resolved']
  },
  {
    name: 'halosignal',
    title: 'label.halopsa.tickets.signals',
    icon: 'thunderbolt-outlined',
    docHelp: '',
    permission: ['listHaloSignals'],
    searchFilters: ['outcome'],
    columns: ['created', 'outcome', 'name', 'subject', 'rule', 'detail'],
    details: ['created', 'source', 'sourceid', 'name', 'subject', 'dedupekey', 'rule', 'outcome', 'detail']
  }
]
