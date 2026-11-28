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
  <div v-if="totals">
    <a-alert type="info" show-icon :message="totals.servicePeriod" style="margin-bottom: 12px" />
    <a-descriptions size="small" bordered :column="2">
      <a-descriptions-item :label="$t('label.halopsa.billing.usage.rows')">{{ totals.usageRowsRead }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.halopsa.billing.clients')">{{ totals.clientsWithUsage }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.halopsa.billing.invoices.read')">{{ totals.recurringInvoicesRead }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.halopsa.billing.changed')">{{ totals.changedLines }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.halopsa.billing.value.change')">{{ totals.estimatedValueChangeExTax }}</a-descriptions-item>
    </a-descriptions>
    <h4 style="margin-top: 16px">{{ $t('label.halopsa.billing.line.states') }}</h4>
    <a-tag v-for="(n, state) in totals.lineStates" :key="state">{{ state }}: {{ n }}</a-tag>
    <h4 style="margin-top: 16px">{{ $t('label.halopsa.billing.unmapped') }}</h4>
    <a-alert v-if="!totals.unmapped || totals.unmapped.length === 0" type="success" show-icon :message="$t('message.halopsa.billing.unmapped.none')" />
    <a-table
v-else
size="small"
:pagination="false"
:columns="unmappedColumns"
:dataSource="unmappedRows"
rowKey="domain" />
    <h4 style="margin-top: 16px">{{ $t('label.halopsa.billing.incomplete') }}</h4>
    <a-alert v-if="!totals.incompleteUsage || totals.incompleteUsage.length === 0" type="success" show-icon :message="$t('message.halopsa.billing.incomplete.none')" />
    <a-table
      v-else
      size="small"
      :pagination="false"
      :columns="incompleteColumns"
      :dataSource="incompleteRows"
      rowKey="domain" />
    <a-alert v-if="totals.usageRowsOnSystemVmIds" type="warning" show-icon style="margin-top: 8px" :message="$t('label.halopsa.billing.systemvm.rows') + ': ' + totals.usageRowsOnSystemVmIds" />
    <h4 style="margin-top: 16px">{{ $t('label.halopsa.billing.excluded') }}</h4>
    <a-tag v-for="(q, reason) in totals.excludedUnitDays" :key="reason">{{ reason }}: {{ q }}</a-tag>
    <h4 style="margin-top: 16px">{{ $t('label.halopsa.billing.types.nosku') }}</h4>
    <a-tag v-for="(n, t) in totals.usageTypesWithoutSku" :key="t">{{ t }}: {{ n }}</a-tag>
  </div>
  <a-alert v-else-if="resource.error" type="error" show-icon :message="resource.error" />
  <a-alert v-else type="info" show-icon :message="$t('message.halopsa.billing.collecting')" />
</template>

<script>
export default {
  name: 'BillingRunSummaryTab',
  props: {
    resource: {
      type: Object,
      required: true
    }
  },
  data () {
    return {
      incompleteColumns: [
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.halopsa.billing.resources'), dataIndex: 'resources', width: 120 },
        { title: this.$t('label.halopsa.billing.resource.days'), dataIndex: 'units' }
      ],
      unmappedColumns: [
        { title: this.$t('label.domain'), dataIndex: 'domain' },
        { title: this.$t('label.halopsa.billing.resources'), dataIndex: 'resources', width: 120 },
        { title: this.$t('label.halopsa.billing.unit.days'), dataIndex: 'units' }
      ]
    }
  },
  computed: {
    totals () {
      try {
        return this.resource.totals ? JSON.parse(this.resource.totals) : null
      } catch (e) {
        return null
      }
    },
    incompleteRows () {
      return (this.totals.incompleteUsage || []).map(u => ({
        domain: u.domain,
        resources: u.resources,
        units: Object.entries(u.resourceDays).map(([k, q]) => k + ' ' + q).join(', ')
      }))
    },
    unmappedRows () {
      return (this.totals.unmapped || []).map(u => ({
        domain: u.domain,
        resources: u.resources,
        units: Object.entries(u.unitDays).map(([k, q]) => k + ' ' + q).join(', ')
      }))
    }
  }
}
</script>
