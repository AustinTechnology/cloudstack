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

<template>
  <div>
    <h4>{{ $t('label.halopsa.core.assets') }}</h4>
    <HaloAssetPanel :resource="resource" style="margin-bottom: 20px" />
    <h4>{{ $t('label.halopsa.core.tickets') }}</h4>
    <HaloTicketPanel :resource="resource" style="margin-bottom: 20px" />
    <h4>{{ $t('label.halopsa.core.history') }}</h4>
    <HaloHistoryPanel resourceType="VirtualMachine" :resourceId="resource.id" />
  </div>
</template>

<script>
// The "Halo" tab of a virtual machine. Core owns this file; the assets and tickets lanes replace only their own panel component.
import HaloAssetPanel from '@/views/halopsa/assets/AssetPanel.vue'
import HaloTicketPanel from '@/views/halopsa/tickets/TicketPanel.vue'
import HaloHistoryPanel from '@/views/halopsa/core/HistoryPanel.vue'

export default {
  name: 'ResourceHaloTab',
  components: { HaloAssetPanel, HaloTicketPanel, HaloHistoryPanel },
  props: {
    resource: {
      type: Object,
      required: true
    }
  }
}
</script>
