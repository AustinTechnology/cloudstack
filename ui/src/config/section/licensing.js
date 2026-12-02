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
import NotInstalled from '@/views/licensing/components/NotInstalled.vue'

// Top-level Licensing (SPLA) menu, between Voice and Key management (router.js). There is no section-level `permission`: every child names the list API
// that decides whether it shows, so a customer sees only the pages their role may read and the menu hides itself when nothing is allowed.
// Pages live in views/licensing/<Name>.vue and are owned by their lane. Until a lane's file exists the entry shows a "not installed" page, so core can
// ship the whole menu and the lanes never edit this file.
const views = require.context('../../views/licensing', false, /^\.\/[A-Z][A-Za-z]+\.vue$/)

const page = (name) => shallowRef(views.keys().includes('./' + name + '.vue')
  ? defineAsyncComponent(() => import('@/views/licensing/' + name + '.vue'))
  : NotInstalled)

export default {
  name: 'licensing',
  title: 'label.spla',
  icon: 'safety-certificate-outlined',
  children: [
    { name: 'splaproducts', title: 'label.spla.products', icon: 'appstore-outlined', permission: ['listSplaProducts'], component: page('Products') },
    { name: 'splaassignments', title: 'label.spla.assignments', icon: 'audit-outlined', permission: ['listSplaAssignments'], component: page('Assignments') },
    { name: 'splainstances', title: 'label.spla.instances', icon: 'desktop-outlined', permission: ['listSplaVms'], component: page('Instances') },
    { name: 'splahosts', title: 'label.spla.hosts', icon: 'cluster-outlined', permission: ['listSplaHosts'], component: page('Hosts') },
    { name: 'spladirectory', title: 'label.spla.directory', icon: 'team-outlined', permission: ['listSplaDirectorySources'], component: page('Directory') },
    { name: 'splausage', title: 'label.spla.usage', icon: 'bar-chart-outlined', permission: ['listSplaUsage'], component: page('Usage') },
    { name: 'splareports', title: 'label.spla.reports', icon: 'file-text-outlined', permission: ['listSplaReports'], component: page('Reports') }
  ]
}
