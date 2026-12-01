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
import NotInstalled from '@/views/voice/components/NotInstalled.vue'

// Top-level Voice menu, between Images and Key management (router.js). There is no section-level `permission`: every child names the list or
// create API that decides whether it shows, so a customer loses the admin pages by role alone and the menu hides itself when nothing is allowed.
// Pages live in views/voice/<Name>.vue and are owned by their lane. Until a lane's file exists the menu entry shows a "not installed" page, so core
// can ship the whole menu and the lanes never edit this file.
const views = require.context('../../views/voice', false, /^\.\/[A-Z][A-Za-z]+\.vue$/)

const page = (name) => shallowRef(views.keys().includes('./' + name + '.vue')
  ? defineAsyncComponent(() => import('@/views/voice/' + name + '.vue'))
  : NotInstalled)

export default {
  name: 'voice',
  title: 'label.voice',
  icon: 'phone-outlined',
  children: [
    { name: 'voicetrunks', title: 'label.voice.trunks', icon: 'api-outlined', permission: ['listVoiceTrunks'], component: page('Trunks') },
    { name: 'voicenumbers', title: 'label.voice.numbers', icon: 'number-outlined', permission: ['listVoiceNumbers'], component: page('Numbers') },
    { name: 'voiceemergency', title: 'label.voice.emergency', icon: 'environment-outlined', permission: ['listVoiceEmergencyLocations'], component: page('EmergencyLocations') },
    { name: 'voicedialplans', title: 'label.voice.dialplans', icon: 'branches-outlined', permission: ['listVoiceDialplans'], component: page('Dialplans') },
    { name: 'voiceporting', title: 'label.voice.porting', icon: 'import-outlined', permission: ['listVoicePorts'], component: page('Porting') },
    { name: 'voiceusage', title: 'label.voice.usage', icon: 'bar-chart-outlined', permission: ['listVoiceUsage'], component: page('Usage') },
    { name: 'voiceofferings', title: 'label.voice.offerings', icon: 'tag-outlined', permission: ['listVoiceOfferings', 'createVoiceOffering'], component: page('Offerings') },
    { name: 'voicepbxs', title: 'label.voice.pbxs', icon: 'cloud-server-outlined', permission: ['listVoicePbxs'], component: page('Pbxs') },
    { name: 'voicephones', title: 'label.voice.phones', icon: 'mobile-outlined', permission: ['listVoicePhones'], component: page('Phones') },
    { name: 'voicesettings', title: 'label.voice.settings', icon: 'setting-outlined', permission: ['listVoiceProviders'], component: shallowRef(defineAsyncComponent(() => import('@/views/voice/Settings.vue'))) }
  ]
}
