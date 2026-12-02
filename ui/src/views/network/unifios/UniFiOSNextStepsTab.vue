<!-- Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License. -->

<template>
  <div>
    <a-alert v-if="state !== 'active'" type="info" showIcon :message="$t('message.unifios.nextsteps.state', { state })" style="margin-bottom: 12px" />
    <next-steps v-else :controller="resource" />
  </div>
</template>

<script>
import NextSteps from './NextSteps.vue'

// Overview-tab companion (DESIGN 7.4): the same next-steps block the wizard ends with.
export default {
  name: 'UniFiOSNextStepsTab',
  components: { NextSteps },
  props: {
    resource: { type: Object, required: true },
    loading: { type: Boolean, default: false }
  },
  computed: {
    state () { return this.resource.state || 'active' }
  }
}
</script>
