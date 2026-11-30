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
    <span class="lbl"><control-outlined /> {{ label }}</span>
    <a-tag v-for="r in shown" :key="r.type" :color="color(r)">
      {{ r.type }}: {{ r.used }} of {{ r.max < 0 ? $t('label.voice.core.unlimited') : r.max }}<template v-if="full(r)"> — {{ $t('label.voice.core.limit.reached') }}</template>
    </a-tag>
  </div>
</template>

<script>
import { callAPI } from '@/api'
import store from '@/store'
import { listOf } from '../util'

// "3 of 5 trunks" next to the create buttons (DESIGN 5.3). Always asks for one domain (listVoiceLimits domainid): the one the page passes, else the
// caller's own. A root admin (who has no domain of their own to speak of) sees the panel only once a domain is chosen (the page's Domain filter),
// labelled with that domain's name; a Domain Admin and a user see their own domain. Emits `state` with
// { full: true|false } for the first resource so a page can disable its Create button with the reason.
export default {
  name: 'VoiceLimitNotice',
  props: { resources: { type: Array, required: true }, domainid: { type: String, default: null } },
  emits: ['state'],
  data () {
    return { rows: [] }
  },
  computed: {
    user () { return store.getters.userInfo || {} },
    admin () { return this.user.roletype === 'Admin' },
    target () { return this.domainid || (this.admin ? null : this.user.domainid) || null },
    shown () { return this.target ? this.rows.filter(r => this.resources.includes(r.type)) : [] },
    label () {
      const name = this.shown.length ? this.shown[0].domain : ''
      return this.admin && name ? this.$t('label.voice.core.limits.of', { domain: name }) : this.$t('label.voice.core.limits.yours')
    }
  },
  watch: {
    target () { this.load() }
  },
  created () { this.load() },
  methods: {
    load () {
      if (!this.target) {
        this.rows = []
        this.$emit('state', { full: false, limits: [] })
        return
      }
      callAPI('listVoiceLimits', { domainid: this.target }).then(json => {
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
