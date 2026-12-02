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
  <a-modal
    :visible="true"
    :title="share ? $t('label.fileserver.share.edit') : $t('label.fileserver.share.create')"
    :maskClosable="false"
    :confirmLoading="loading"
    :okText="$t('label.ok')"
    :cancelText="$t('label.cancel')"
    @ok="submit"
    @cancel="$emit('close')">
    <a-form layout="vertical" :model="form" :ref="formRef" :rules="rules">
      <a-form-item name="name" :label="$t('label.name')">
        <a-input v-model:value="form.name" :disabled="!!share" v-focus="!share" />
        <div class="hint">{{ $t('label.fileserver.share.name.hint') }}</div>
      </a-form-item>
      <a-form-item name="description" :label="$t('label.description')">
        <a-input v-model:value="form.description" :maxlength="255" />
      </a-form-item>
      <a-form-item :label="$t('label.fileserver.share.abe')">
        <a-switch v-model:checked="form.abe" />
        <span class="hint inline">{{ $t('label.fileserver.share.abe.hint') }}</span>
      </a-form-item>
      <a-form-item name="quotagib" :label="$t('label.fileserver.share.quota')">
        <a-input-number v-model:value="form.quotagib" :min="0" :precision="2" style="width: 160px" />
        <span class="hint inline">{{ $t('label.fileserver.share.quota.hint') }}</span>
      </a-form-item>
      <a-alert v-if="!joined" type="warning" showIcon :message="$t('message.fileserver.share.needs.join')" style="margin-bottom: 12px" />
      <a-form-item v-for="level in levels" :key="level" :label="$t('label.fileserver.share.' + level)">
        <a-select
          v-model:value="form[level]"
          mode="tags"
          :tokenSeparators="[',']"
          :disabled="!joined"
          :placeholder="$t('label.fileserver.share.principals.placeholder')" />
      </a-form-item>
      <div class="hint" v-if="share">{{ $t('message.fileserver.share.acl.readd') }}</div>
      <div class="hint" v-else>{{ $t('message.fileserver.share.acl.default') }}</div>
    </a-form>
  </a-modal>
</template>

<script>
import { ref, reactive } from 'vue'
import { postAPI } from '@/api'
import { csvList, validShareName } from './fileServerModel'

export default {
  name: 'ShareForm',
  props: {
    server: { type: Object, required: true },
    share: { type: Object, default: null }
  },
  emits: ['close', 'done'],
  data () {
    return { loading: false, levels: ['fullcontrol', 'change', 'read'] }
  },
  computed: {
    joined () {
      return this.server.directorystate === 'joined' || this.server.directorystate === 'degraded'
    }
  },
  created () {
    this.formRef = ref()
    const s = this.share
    this.form = reactive({
      name: s ? s.name : '',
      description: s ? s.description : '',
      abe: s ? s.abe !== false : true,
      quotagib: s && s.quotabytes ? Number((s.quotabytes / 1073741824).toFixed(2)) : 0,
      fullcontrol: s ? csvList(s.fullcontrol) : [],
      change: s ? csvList(s.change) : [],
      read: s ? csvList(s.read) : []
    })
    this.initial = JSON.stringify([this.form.fullcontrol, this.form.change, this.form.read])
    this.rules = {
      name: [{
        validator: async (rule, value) => {
          if (this.share || validShareName(value)) return Promise.resolve()
          return Promise.reject(this.$t('message.fileserver.share.name.invalid'))
        }
      }]
    }
  },
  methods: {
    submit () {
      this.formRef.value.validate().then(() => {
        const f = this.form
        const params = { description: f.description || '', abe: f.abe }
        const bytes = Math.round((f.quotagib || 0) * 1073741824)
        const listsChanged = JSON.stringify([f.fullcontrol, f.change, f.read]) !== this.initial
        let api = 'createFileShare'
        if (this.share) {
          api = 'updateFileShare'
          params.id = this.share.id
          params.quotabytes = bytes
          if (listsChanged) {
            this.levels.forEach(l => { params[l] = f[l].join(',') })
          }
        } else {
          params.fileserverid = this.server.id
          params.name = f.name
          if (bytes > 0) params.quotabytes = bytes
          this.levels.forEach(l => { if (f[l].length) params[l] = f[l].join(',') })
        }
        this.loading = true
        postAPI(api, params).then(json => {
          const key = api.toLowerCase() + 'response'
          this.$pollJob({
            jobId: json[key].jobid,
            title: this.$t(this.share ? 'label.fileserver.share.edit' : 'label.fileserver.share.create'),
            description: this.share ? this.share.name : f.name,
            successMethod: () => this.$emit('done'),
            errorMethod: () => this.$emit('done')
          })
          this.$emit('close')
        }).catch(error => {
          this.$notifyError(error)
        }).finally(() => { this.loading = false })
      }).catch(() => {})
    }
  }
}
</script>

<style scoped>
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
.hint.inline { margin-left: 8px; }
</style>
