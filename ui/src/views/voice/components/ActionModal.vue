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
  <a-modal
    :visible="visible"
    :title="spec.title"
    :width="spec.width || 560"
    :ok-text="spec.okText || 'OK'"
    :ok-type="spec.danger ? 'danger' : 'primary'"
    :ok-button-props="{ disabled: !canSubmit, danger: !!spec.danger }"
    :confirm-loading="busy"
    :mask-closable="false"
    @ok="submit"
    @cancel="$emit('cancel')">
    <a-alert v-if="spec.warning" type="warning" show-icon :message="spec.warning" style="margin-bottom: 16px" />
    <p v-if="spec.text" style="white-space: pre-line">{{ spec.text }}</p>
    <a-form layout="vertical">
      <template v-for="f in fields" :key="f.name">
        <a-form-item
          v-if="!f.show || f.show(values)"
          :label="f.label"
          :required="!!f.required"
          :extra="helpOf(f)"
          :validate-status="noticeOf(f) && noticeOf(f).type === 'error' ? 'error' : undefined">
          <a-input v-if="!f.type || f.type === 'text'" v-model:value="values[f.name]" :placeholder="f.placeholder" :disabled="disabledOf(f)" />
          <a-input-password v-else-if="f.type === 'password'" v-model:value="values[f.name]" :placeholder="f.placeholder" autocomplete="new-password" />
          <a-textarea v-else-if="f.type === 'textarea'" v-model:value="values[f.name]" :rows="f.rows || 3" :placeholder="f.placeholder" />
          <a-input-number v-else-if="f.type === 'number'" v-model:value="values[f.name]" :min="f.min" :max="f.max" style="width: 160px" />
          <input
            v-else-if="f.type === 'date'"
            v-model="values[f.name]"
            type="date"
            :min="f.min"
            class="ant-input"
            style="width: 200px">
          <a-switch v-else-if="f.type === 'switch'" v-model:checked="values[f.name]" />
          <a-select
            v-else-if="f.type === 'select' || f.type === 'multiselect'"
            v-model:value="values[f.name]"
            :mode="f.type === 'multiselect' ? 'multiple' : undefined"
            show-search
            option-filter-prop="label"
            :options="optionsOf(f)"
            :placeholder="f.placeholder || 'Select'"
            :disabled="disabledOf(f)"
            :loading="!!(f.loading && f.loading(values))"
            style="width: 100%" />
          <a-alert
            v-if="noticeOf(f)"
            :type="noticeOf(f).type"
            :message="noticeOf(f).message"
            show-icon
            style="margin-top: 6px" />
        </a-form-item>
      </template>
    </a-form>
    <div v-if="spec.typed" style="margin-top: 8px">
      <p>
        Type <strong>{{ typedValue }}</strong> to confirm.
      </p>
      <a-input v-model:value="typedInput" :placeholder="typedValue" />
    </div>
  </a-modal>
</template>

<script>
// A form dialog driven by a spec ({ title, text, warning, fields, typed, danger, okText }). It only collects values: the caller runs the API
// and keeps `busy` on until the call returns, so the dialog never closes on a call that is still running or has failed.
export default {
  name: 'VoiceActionModal',
  props: {
    visible: { type: Boolean, default: false },
    spec: { type: Object, default: () => ({}) },
    record: { type: Object, default: null },
    busy: { type: Boolean, default: false }
  },
  emits: ['ok', 'cancel'],
  data () {
    return { values: {}, typedInput: '' }
  },
  computed: {
    fields () {
      return this.spec.fields || []
    },
    typedValue () {
      return this.spec.typed ? (typeof this.spec.typed === 'function' ? this.spec.typed(this.record) : this.spec.typed) : ''
    },
    canSubmit () {
      if (this.spec.typed && this.typedInput !== this.typedValue) return false
      if (this.fields.some(f => (!f.show || f.show(this.values)) && this.noticeOf(f) && this.noticeOf(f).type === 'error')) return false
      return this.fields.every(f => !f.required || (f.show && !f.show(this.values)) || (Array.isArray(this.values[f.name]) ? this.values[f.name].length : (this.values[f.name] !== undefined && this.values[f.name] !== '' && this.values[f.name] !== null)))
    }
  },
  watch: {
    // a field may `format` its text as it is typed (a MAC) and may react to a change (load what depends on the PBX picked)
    values: {
      deep: true,
      handler (now) {
        if (!this.visible) return
        const before = this.previous || {}
        this.previous = { ...now }
        this.fields.forEach(f => {
          if (f.format && typeof now[f.name] === 'string') {
            const formatted = f.format(now[f.name])
            if (formatted !== now[f.name]) this.values[f.name] = formatted
          }
        })
        this.fields.forEach(f => {
          if (f.onChange && now[f.name] !== before[f.name]) f.onChange(this.values, now[f.name])
        })
      }
    },
    visible (v) {
      if (v) {
        this.typedInput = ''
        const init = {}
        this.fields.forEach(f => {
          const d = typeof f.default === 'function' ? f.default(this.record) : f.default
          init[f.name] = d !== undefined ? d : (f.type === 'multiselect' ? [] : (f.type === 'switch' ? false : ''))
        })
        this.values = init
        this.previous = { ...init }
        if (this.spec.onOpen) this.spec.onOpen(this.values)
      } else {
        // never keep a typed password around once the dialog is closed
        this.values = {}
      }
    }
  },
  methods: {
    helpOf (f) {
      return typeof f.help === 'function' ? f.help(this.values) : f.help
    },
    disabledOf (f) {
      return typeof f.disabled === 'function' ? f.disabled(this.values) : f.disabled
    },
    // { type: 'error' | 'warning' | 'info', message }: an error also blocks the OK button
    noticeOf (f) {
      return f.notice ? f.notice(this.values) : null
    },
    optionsOf (f) {
      const o = typeof f.options === 'function' ? f.options(this.record, this.values) : f.options
      return (o || []).map(x => (typeof x === 'string' ? { value: x, label: x } : x))
    },
    submit () {
      this.$emit('ok', { ...this.values })
    }
  }
}
</script>
