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

export default [
  {
    name: 'halomapping',
    title: 'label.halopsa.core.mapping',
    icon: 'link-outlined',
    docHelp: '',
    permission: ['listHaloCustomerMappings'],
    searchFilters: ['domainid'],
    columns: ['haloclientname', 'haloclientid', 'scope', 'domainpath', 'resourcetype', 'serviceclass', 'billable', 'validfrom', 'validto', 'state'],
    details: ['id', 'haloclientid', 'haloclientname', 'scope', 'domainpath', 'domainid', 'projectid', 'resourcetype', 'resourceid', 'serviceclass', 'billable', 'halositeid',
      'halorecurringinvoiceid', 'validfrom', 'validto', 'state', 'voidedreason', 'note', 'created'],
    tabs: [
      {
        name: 'details',
        component: shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue')))
      },
      {
        name: 'halopsa.history',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/core/MappingHistoryTab.vue')))
      }
    ],
    actions: [
      {
        api: 'createHaloCustomerMapping',
        icon: 'plus-outlined',
        label: 'label.halopsa.core.mapping.create',
        message: 'message.halopsa.core.mapping.create',
        listView: true,
        args: ['domainid', 'haloclientid', 'serviceclass', 'billable', 'validfrom', 'note'],
        mapping: {
          domainid: {
            api: 'listDomains',
            params: { listall: true, details: 'min' }
          },
          serviceclass: {
            options: ['customer', 'managed-service', 'internal']
          }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'importHaloCustomerMappings',
        icon: 'upload-outlined',
        label: 'label.halopsa.core.mapping.import',
        listView: true,
        popup: true,
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/core/ImportMappings.vue'))),
        show: () => { return isAdmin() }
      },
      {
        api: 'endHaloCustomerMapping',
        icon: 'stop-outlined',
        label: 'label.halopsa.core.mapping.end',
        message: 'message.halopsa.core.mapping.end',
        dataView: true,
        args: ['enddate'],
        show: (record) => { return isAdmin() && (record.state === 'current' || record.state === 'future') && !record.validto }
      },
      {
        api: 'voidHaloCustomerMapping',
        icon: 'delete-outlined',
        label: 'label.halopsa.core.mapping.void',
        message: 'message.halopsa.core.mapping.void',
        dataView: true,
        args: ['reason'],
        show: (record) => { return isAdmin() && record.state !== 'void' }
      }
    ]
  },
  {
    name: 'haloprovider',
    title: 'label.halopsa.core.provider',
    icon: 'api-outlined',
    docHelp: '',
    permission: ['listHaloProviders'],
    columns: ['name', 'baseurl', 'tenant', 'clientid', 'enabled', 'updated'],
    details: ['id', 'name', 'baseurl', 'authurl', 'tenant', 'clientid', 'scope', 'enabled', 'created', 'updated'],
    actions: [
      {
        api: 'addHaloProvider',
        icon: 'plus-outlined',
        label: 'label.halopsa.core.provider.add',
        listView: true,
        args: ['name', 'baseurl', 'authurl', 'tenant', 'clientid', 'clientsecret', 'scope', 'enabled'],
        show: () => { return isAdmin() }
      },
      {
        api: 'updateHaloProvider',
        icon: 'edit-outlined',
        label: 'label.halopsa.core.provider.update',
        dataView: true,
        args: ['name', 'baseurl', 'authurl', 'tenant', 'clientid', 'clientsecret', 'scope', 'enabled'],
        show: () => { return isAdmin() }
      },
      {
        api: 'testHaloProvider',
        icon: 'check-circle-outlined',
        label: 'label.halopsa.core.provider.test',
        dataView: true,
        popup: true,
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/core/TestProvider.vue'))),
        show: () => { return isAdmin() }
      },
      {
        api: 'deleteHaloProvider',
        icon: 'delete-outlined',
        label: 'label.halopsa.core.provider.delete',
        message: 'message.halopsa.core.provider.delete',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'halosync',
    title: 'label.halopsa.core.sync',
    icon: 'sync-outlined',
    docHelp: '',
    permission: ['listHaloSyncStatus'],
    columns: ['stream', 'lastsuccess', 'lastrun', 'consecutivefailures', 'lasterror', 'registered'],
    details: ['stream', 'lastrun', 'lastsuccess', 'consecutivefailures', 'lasterror', 'cursor', 'registered'],
    actions: [
      {
        api: 'runHaloSync',
        icon: 'caret-right-outlined',
        label: 'label.halopsa.core.sync.run',
        message: 'message.halopsa.core.sync.run',
        listView: true,
        args: ['stream'],
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'halooutbox',
    title: 'label.halopsa.core.outbox',
    icon: 'database-outlined',
    docHelp: '',
    permission: ['listHaloOutbox'],
    searchFilters: ['feature', 'state'],
    columns: ['created', 'feature', 'operation', 'state', 'method', 'path', 'naturalkey'],
    details: ['id', 'feature', 'operation', 'naturalkey', 'mode', 'state', 'method', 'path', 'httpstatus', 'summary', 'haloobjecttype', 'haloobjectid', 'attempts', 'error',
      'payload', 'created', 'sent', 'verified']
  }
]
