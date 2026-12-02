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
  <a-form layout="vertical" :model="form" :ref="formRef" :rules="rules" autocomplete="off">
    <a-form-item name="realm" :label="$t('label.fileserver.realm')">
      <a-input v-model:value="form.realm" placeholder="corp.example.com" />
    </a-form-item>
    <a-form-item name="username" :label="$t('label.fileserver.join.username')">
      <a-input v-model:value="form.username" autocomplete="off" />
      <div class="hint">{{ $t('label.fileserver.join.username.hint') }}</div>
    </a-form-item>
    <a-form-item name="password" :label="$t('label.password')">
      <a-input-password v-model:value="form.password" autocomplete="new-password" />
      <div class="hint">{{ $t('message.fileserver.join.password') }}</div>
    </a-form-item>
    <a-form-item name="ou" :label="$t('label.fileserver.ou')">
      <a-input v-model:value="form.ou" placeholder="Servers/FileServers" />
    </a-form-item>
    <a-form-item name="admingroup" :label="$t('label.fileserver.admingroup')">
      <a-input v-model:value="form.admingroup" placeholder="File Server Admins" />
      <div class="hint">{{ $t('label.fileserver.admingroup.hint') }}</div>
    </a-form-item>
  </a-form>
</template>

<script>
import { ref, reactive } from 'vue'
import { validRealm } from './fileServerModel'

// Realm and delegated-join credentials. The password lives only in this form's state until the call is made; clear() wipes it.
export default {
  name: 'FileServerJoinForm',
  props: {
    server: { type: Object, default: null },
    realmOptional: { type: Boolean, default: false }
  },
  created () {
    this.formRef = ref()
    this.form = reactive({ realm: (this.server && this.server.realm) || '', username: '', password: '', ou: (this.server && this.server.ou) || '', admingroup: '' })
    this.rules = {
      realm: [{
        validator: async (rule, v) => {
          if (this.realmOptional && !v) return Promise.resolve()
          return validRealm(v) ? Promise.resolve() : Promise.reject(this.$t('message.fileserver.join.realm.invalid'))
        }
      }],
      username: [{ required: true, message: this.$t('label.required') }],
      password: [{ required: true, message: this.$t('label.required') }]
    }
  },
  methods: {
    // The API parameters, or null when the form is invalid (the form then shows why)
    params () {
      const f = this.form
      const ok = validRealm(f.realm) && !!f.username && !!f.password
      if (!ok) {
        this.formRef.value.validate().catch(() => {})
        return null
      }
      const p = { realm: f.realm.trim(), username: f.username.trim(), password: f.password }
      if (f.ou) p.ou = f.ou.trim()
      if (f.admingroup) p.admingroup = f.admingroup.trim()
      return p
    },
    clear () {
      this.form.password = ''
      this.form.username = ''
    }
  }
}
</script>

<style scoped>
.hint { color: rgba(0, 0, 0, 0.45); font-size: 12px; }
</style>
