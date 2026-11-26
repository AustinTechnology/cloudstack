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
    <a-descriptions size="small" :column="1" bordered style="margin-bottom: 16px">
      <a-descriptions-item :label="$t('label.siteconnection.plan')">{{ resource.planname }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.siteconnection.speed')">
        <span v-if="resource.speeddown">{{ resource.speeddown }} / {{ resource.speedup }} Mbps</span>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('label.siteconnection.technology')">{{ resource.technology }}</a-descriptions-item>
      <a-descriptions-item :label="$t('label.siteconnection.sla')">{{ (resource.details || {}).nbn_sla }}</a-descriptions-item>
    </a-descriptions>

    <template v-if="canChange">
      <a-spin :spinning="loadingPlans">
        <a-alert v-if="plans.unavailablereason" type="info" show-icon :message="plans.unavailablereason" style="margin-bottom: 12px" />
        <a-alert v-if="plans.note" type="info" :message="plans.note" style="margin-bottom: 12px" />
        <a-alert
          v-for="p in (plans.pending || [])"
          :key="(p.name || '') + (p.effective || '')"
          type="warning"
          show-icon
          :message="$t('label.siteconnection.pending.change') + ': ' + p.name + (p.effective ? ' ' + $t('label.siteconnection.from.date') + ' ' + p.effective : '')"
          style="margin-bottom: 12px" />
        <template v-if="(plans.available || []).length">
          <div style="margin-bottom: 8px">
            <a-checkbox v-model:checked="applyNow">{{ $t('label.siteconnection.apply.now') }}</a-checkbox>
          </div>
          <a-table
            size="small"
            :columns="columns"
            :dataSource="plans.available"
            :rowKey="item => item.ref"
            :pagination="false">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'speed'">{{ record.speeddown }} / {{ record.speedup }} Mbps</template>
              <template v-if="column.dataIndex === 'monthlycostcents'">
                <span v-if="record.monthlycostcents != null">${{ (record.monthlycostcents / 100).toFixed(2) }}</span>
              </template>
              <template v-if="column.key === 'actions'">
                <a-popconfirm
                  :title="$t('message.siteconnection.confirm.plan', { plan: record.name, name: resource.name })"
                  :okText="$t('label.yes')"
                  :cancelText="$t('label.no')"
                  @confirm="changePlan(record)">
                  <a-button size="small" :loading="changing === record.ref" :disabled="!!changing">{{ $t('label.siteconnection.change.plan') }}</a-button>
                </a-popconfirm>
              </template>
            </template>
          </a-table>
        </template>
      </a-spin>
    </template>
  </div>
</template>

<script>
import { getAPI, postAPI } from '@/api'

export default {
  name: 'SiteConnectionPlanTab',
  props: {
    resource: {
      type: Object,
      required: true
    },
    loading: {
      type: Boolean,
      default: false
    }
  },
  data () {
    return {
      plans: {},
      loadingPlans: false,
      changing: null,
      applyNow: false,
      columns: [
        { title: this.$t('label.name'), dataIndex: 'name' },
        { title: this.$t('label.siteconnection.speed'), dataIndex: 'speed' },
        { title: this.$t('label.siteconnection.monthly.cost'), dataIndex: 'monthlycostcents' },
        { title: this.$t('label.siteconnection.warning'), dataIndex: 'warning' },
        { key: 'actions', title: '' }
      ]
    }
  },
  computed: {
    canChange () {
      return 'listSiteConnectionPlans' in this.$store.getters.apis
    }
  },
  created () {
    this.fetchPlans()
  },
  methods: {
    fetchPlans () {
      if (!this.canChange) {
        return
      }
      this.loadingPlans = true
      getAPI('listSiteConnectionPlans', { id: this.resource.id }).then(json => {
        this.plans = json.listsiteconnectionplansresponse.siteconnectionplans || {}
      }).catch(error => {
        this.$notifyError(error)
      }).finally(() => {
        this.loadingPlans = false
      })
    },
    changePlan (plan) {
      this.changing = plan.ref
      postAPI('changeSiteConnectionPlan', { id: this.resource.id, plan: plan.ref, now: this.applyNow }).then(response => {
        this.$pollJob({
          jobId: response.changesiteconnectionplanresponse.jobid,
          title: this.$t('label.siteconnection.change.plan'),
          description: `${this.resource.name}: ${plan.name}`,
          successMessage: this.$t('message.siteconnection.plan.requested'),
          successMethod: () => {
            this.changing = null
            this.fetchPlans()
          },
          errorMethod: () => { this.changing = null },
          loadingMessage: this.$t('label.siteconnection.change.plan'),
          catchMessage: this.$t('error.fetching.async.job.result'),
          catchMethod: () => { this.changing = null }
        })
      }).catch(error => {
        this.$notifyError(error)
        this.changing = null
      })
    }
  }
}
</script>
