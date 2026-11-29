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
under the License.
-->
<template>
  <div v-if="shown.length" class="limit-notice">
    <span class="lbl"><control-outlined /> {{ $t('label.voice.core.limits.yours') }}</span>
    <a-tag v-for="r in shown" :key="r.type" :color="color(r)">
      {{ r.type }}: {{ r.used }} of {{ r.max < 0 ? $t('label.voice.core.unlimited') : r.max }}<template v-if="full(r)"> — {{ $t('label.voice.core.limit.reached') }}</template>
    </a-tag>
  </div>
</template>

<script>
import { callAPI } from '@/api'
import { listOf } from '../util'

// "3 of 5 trunks" next to the create buttons (DESIGN 5.3). Reads listVoiceLimits for the caller's own domain; emits `state` with
// { full: true|false } for the first resource so a page can disable its Create button with the reason.
export default {
  name: 'VoiceLimitNotice',
  props: { resources: { type: Array, required: true }, domainid: { type: String, default: null } },
  emits: ['state'],
  data () {
    return { rows: [] }
  },
  computed: {
    shown () { return this.rows.filter(r => this.resources.includes(r.type)) }
  },
  created () { this.load() },
  methods: {
    load () {
      const params = this.domainid ? { domainid: this.domainid } : {}
      callAPI('listVoiceLimits', params).then(json => {
        this.rows = listOf(json, 'listVoiceLimits', 'voicelimit').map(r => ({ ...r, used: Number(r.used), max: Number(r.max) }))
        this.$emit('state', { full: this.shown.some(r => this.full(r)), limits: this.shown })
      }).catch(() => { this.rows = [] })
    },
    full (r) { return r.max >= 0 && r.used >= r.max },
    color (r) { return this.full(r) ? 'red' : (r.max >= 0 && r.used >= r.max - 1 ? 'orange' : 'blue') }
  }
}
</script>

<style scoped>
.limit-notice { margin-bottom: 12px; display: flex; gap: 6px; align-items: center; flex-wrap: wrap; }
.lbl { color: rgba(0, 0, 0, 0.55); margin-right: 4px; }
</style>
