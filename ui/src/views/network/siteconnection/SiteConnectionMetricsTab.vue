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
    <div style="display: flex; gap: 12px; align-items: center; margin-bottom: 12px">
      <a-radio-group v-model:value="range" button-style="solid" @change="fetchAll">
        <a-radio-button value="1">24 h</a-radio-button>
        <a-radio-button value="7">7 days</a-radio-button>
        <a-radio-button value="30">30 days</a-radio-button>
      </a-radio-group>
      <a-button type="link" @click="fetchAll"><reload-outlined /> {{ $t('label.refresh') }}</a-button>
    </div>
    <a-spin :spinning="loading">
      <a-row :gutter="[16, 16]">
        <a-col :span="24" :xl="12">
          <h4>{{ $t('label.siteconnection.latency') }}</h4>
          <Line v-if="latency.labels.length" :chart-data="latency" :chart-options="options('ms')" :height="220" />
          <div v-else class="empty">{{ $t('message.siteconnection.no.samples') }}</div>
        </a-col>
        <a-col :span="24" :xl="12">
          <h4>{{ $t('label.siteconnection.usage') }}</h4>
          <Bar v-if="usage.labels.length" :chart-data="usage" :chart-options="options('GB', true)" :height="220" />
          <div v-else class="empty">{{ $t('message.siteconnection.no.usage') }}</div>
        </a-col>
        <a-col :span="24" :xl="12" v-if="sync.labels.length">
          <h4>{{ $t('label.siteconnection.line.sync') }}</h4>
          <Line :chart-data="sync" :chart-options="options('Mbps')" :height="220" />
        </a-col>
        <a-col :span="24" :xl="12" v-if="noise.labels.length">
          <h4>{{ $t('label.siteconnection.line.noise') }}</h4>
          <Line :chart-data="noise" :chart-options="options('dB')" :height="220" />
        </a-col>
      </a-row>
      <div v-if="!sync.labels.length && isDsl" style="margin-top: 8px">
        {{ $t('message.siteconnection.no.line.samples') }}
      </div>
    </a-spin>
  </div>
</template>

<script>
import { getAPI } from '@/api'
import { Line, Bar } from 'vue-chartjs'
import { Chart as ChartJS, Title, Tooltip, Legend, LineElement, BarElement, CategoryScale, LinearScale, PointElement } from 'chart.js'

ChartJS.register(Title, Tooltip, Legend, LineElement, BarElement, CategoryScale, LinearScale, PointElement)

const COLOURS = ['#1890ff', '#52c41a', '#fa8c16', '#eb2f96']

export default {
  name: 'SiteConnectionMetricsTab',
  components: { Line, Bar },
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
      range: '1',
      busy: false,
      latency: { labels: [], datasets: [] },
      sync: { labels: [], datasets: [] },
      noise: { labels: [], datasets: [] },
      usage: { labels: [], datasets: [] }
    }
  },
  computed: {
    isDsl () {
      return ['FTTN', 'FTTB'].includes(this.resource.technology)
    }
  },
  created () {
    this.fetchAll()
  },
  methods: {
    iso (d) {
      return d.toISOString().slice(0, 19) + '+0000'
    },
    label (ts) {
      const d = new Date(ts)
      return this.range === '1' ? d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : d.toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
    },
    series (samples, metrics, names, scale) {
      const times = [...new Set(samples.filter(s => metrics.includes(s.metric)).map(s => s.timestamp))].sort()
      const byKey = {}
      samples.forEach(s => { byKey[s.metric + '|' + s.timestamp] = s.value })
      return {
        labels: times.map(t => this.label(t)),
        datasets: metrics.map((m, i) => ({
          label: names[i],
          data: times.map(t => { const v = byKey[m + '|' + t]; return v === undefined || v === null ? null : v * (scale || 1) }),
          borderColor: COLOURS[i],
          backgroundColor: COLOURS[i],
          pointRadius: 0,
          borderWidth: 1.5,
          spanGaps: false
        })).filter(ds => ds.data.some(v => v !== null))
      }
    },
    fetchAll () {
      const end = new Date()
      const start = new Date(end.getTime() - Number(this.range) * 24 * 3600 * 1000)
      this.busy = true
      const metrics = getAPI('listSiteConnectionMetrics', { id: this.resource.id, startdate: this.iso(start), enddate: this.iso(end) }).then(json => {
        const samples = json.listsiteconnectionmetricsresponse.sample || []
        this.latency = this.series(samples, ['ping_rtt_ms'], [this.$t('label.siteconnection.latency') + ' (ms)'])
        const sync = this.series(samples, ['sync_down', 'sync_up', 'attainable_down', 'attainable_up'], ['Sync down', 'Sync up', 'Attainable down', 'Attainable up'], 0.001)
        this.sync = sync.datasets.length ? sync : { labels: [], datasets: [] }
        const noise = this.series(samples, ['snr_down', 'snr_up', 'attenuation_down', 'attenuation_up'], ['SNR down', 'SNR up', 'Attenuation down', 'Attenuation up'])
        this.noise = noise.datasets.length ? noise : { labels: [], datasets: [] }
      })
      const usageStart = new Date(end.getTime() - Math.max(7, Number(this.range)) * 24 * 3600 * 1000)
      const usage = getAPI('listSiteConnectionUsage', { id: this.resource.id, startdate: this.iso(usageStart), enddate: this.iso(end) }).then(json => {
        const days = json.listsiteconnectionusageresponse.usage || []
        const gb = v => v == null ? null : Math.round(v / 1e7) / 100
        this.usage = {
          labels: days.map(d => d.day.slice(5)),
          datasets: [
            { label: 'Download', data: days.map(d => gb(d.download)), backgroundColor: COLOURS[0] },
            { label: 'Upload', data: days.map(d => gb(d.upload)), backgroundColor: COLOURS[1] }
          ]
        }
      })
      Promise.all([metrics, usage]).catch(error => this.$notifyError(error)).finally(() => { this.busy = false })
    },
    options (unit, stacked) {
      return {
        responsive: true,
        maintainAspectRatio: false,
        animation: false,
        interaction: { mode: 'index', intersect: false },
        plugins: { legend: { position: 'bottom' } },
        scales: {
          x: { stacked: !!stacked, ticks: { maxTicksLimit: 12, autoSkip: true } },
          y: { stacked: !!stacked, beginAtZero: true, title: { display: true, text: unit } }
        }
      }
    }
  }
}
</script>

<style scoped>
.empty {
  padding: 24px 0;
  opacity: 0.6;
}
</style>
