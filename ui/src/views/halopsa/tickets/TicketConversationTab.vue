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
    <a-spin :spinning="busy">
      <a-alert v-if="!actions.length && !busy" type="info" :message="$t('message.halopsa.tickets.no.actions')" style="margin-bottom: 12px" />
      <a-list item-layout="vertical" :dataSource="actions" size="small">
        <template #renderItem="{ item }">
          <a-list-item>
            <a-list-item-meta>
              <template #title>
                <strong>{{ item.who }}</strong>
                <a-tag v-if="item.hidden" color="orange" style="margin-left: 8px">{{ $t('label.halopsa.tickets.internal') }}</a-tag>
                <span style="margin-left: 8px; color: #888">{{ item.when ? $toLocaleDate(item.when) : '' }}</span>
              </template>
            </a-list-item-meta>
            <div style="white-space: pre-wrap">{{ item.note }}</div>
          </a-list-item>
        </template>
      </a-list>
    </a-spin>
    <a-divider />
    <div v-if="resource.open !== false">
      <a-textarea v-model:value="note" :rows="4" :placeholder="$t('label.halopsa.tickets.reply')" />
      <div style="margin-top: 8px; display: flex; gap: 12px; align-items: center">
        <a-checkbox v-if="isRoot" v-model:checked="internal">{{ $t('label.halopsa.tickets.internal') }}</a-checkbox>
        <a-button type="primary" :loading="sending" :disabled="!note.trim()" @click="send">{{ $t('label.halopsa.tickets.send') }}</a-button>
      </div>
    </div>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'

export default {
  name: 'HaloTicketConversationTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      actions: [],
      note: '',
      internal: false,
      busy: false,
      sending: false
    }
  },
  computed: {
    isRoot () {
      return this.$store.getters.userInfo.roletype === 'Admin'
    }
  },
  watch: {
    'resource.id' () {
      this.fetch()
    }
  },
  created () {
    this.fetch()
  },
  methods: {
    fetch () {
      this.busy = true
      getAPI('listHaloTickets', { id: this.resource.id, state: 'all' }).then(json => {
        const t = (json.listhaloticketsresponse.haloticket || [])[0]
        this.actions = (t && t.action) || []
      }).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    send () {
      this.sending = true
      postAPI('addHaloTicketReply', { ticketid: this.resource.id, note: this.note, internal: this.isRoot ? this.internal : undefined }).then(() => {
        this.note = ''
        this.$message.success(this.$t('message.halopsa.tickets.reply.sent'))
        this.fetch()
      }).catch(error => this.$notifyError(error)).finally(() => { this.sending = false })
    }
  }
}
</script>
