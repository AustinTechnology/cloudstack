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
    name: 'haloasset',
    title: 'label.halopsa.assets.links',
    icon: 'cluster-outlined',
    docHelp: '',
    permission: ['listHaloAssetLinks'],
    searchFilters: ['state'],
    columns: ['resourcename', 'haloassetid', 'haloclientid', 'state', 'lastsynced', 'lasterror'],
    details: ['id', 'resourcename', 'resourceid', 'haloclientid', 'halositeid', 'haloassetid', 'state', 'dirty', 'dirtyreason', 'lastsynced', 'lasterror', 'created', 'deactivated'],
    tabs: [
      {
        name: 'details',
        component: shallowRef(defineAsyncComponent(() => import('@/components/view/DetailsTab.vue')))
      },
      {
        name: 'halopsa.history',
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/assets/AssetLinkHistoryTab.vue')))
      }
    ],
    actions: [
      {
        api: 'linkHaloAsset',
        icon: 'link-outlined',
        label: 'label.halopsa.assets.link',
        message: 'message.halopsa.assets.link',
        listView: true,
        args: ['resourceid', 'haloassetid'],
        mapping: {
          resourceid: {
            api: 'listVirtualMachines',
            params: { listall: true }
          }
        },
        show: () => { return isAdmin() }
      },
      {
        api: 'unlinkHaloAsset',
        icon: 'disconnect-outlined',
        label: 'label.halopsa.assets.unlink',
        message: 'message.halopsa.assets.unlink',
        dataView: true,
        show: () => { return isAdmin() }
      }
    ]
  },
  {
    name: 'haloassetsync',
    title: 'label.halopsa.assets.sync',
    icon: 'sync-outlined',
    docHelp: '',
    permission: ['listHaloAssetStatus'],
    columns: ['mode', 'typeconfigured', 'providerconfigured', 'linksbystate', 'dirty', 'lastsuccess', 'lasterror'],
    details: ['mode', 'typeconfigured', 'providerconfigured', 'linksbystate', 'dirty', 'lastrun', 'lastsuccess', 'consecutivefailures', 'lasterror', 'lastsummary', 'outboxstates'],
    actions: [
      {
        api: 'syncHaloAssets',
        icon: 'caret-right-outlined',
        label: 'label.halopsa.assets.sync.plan',
        listView: true,
        popup: true,
        component: shallowRef(defineAsyncComponent(() => import('@/views/halopsa/assets/AssetSync.vue'))),
        show: () => { return isAdmin() }
      },
      {
        api: 'updateHaloAssetTypeMap',
        icon: 'setting-outlined',
        label: 'label.halopsa.assets.typemap',
        message: 'message.halopsa.assets.typemap',
        listView: true,
        args: ['assettypeid', 'keyfieldid', 'fieldmap', 'inactivestatusid', 'enabled'],
        show: () => { return isAdmin() }
      }
    ]
  }
]
