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
    <div v-for="report in reports" :key="report.zoneid">
      <div v-if="reports.length > 1" class="ceph-zone">{{ report.zonename }}</div>
      <div v-for="cls in (report.deviceclass || [])" :key="report.zoneid + cls.name" class="ceph-class">
        <div class="ceph-class-title" @click="toggle(report.zoneid + cls.name)">
          <strong>Ceph {{ cls.name.toUpperCase() }}</strong>
          <a-button type="link" size="small" class="ceph-toggle">
            <caret-down-outlined v-if="expanded[report.zoneid + cls.name]" />
            <caret-right-outlined v-else />
          </a-button>
        </div>
        <div class="ceph-bar-label">{{ $t('label.ceph.raw.used') }}</div>
        <a-progress
          status="active"
          :percent="percent(cls.usedrawbytes, cls.totalbytes)"
          :format="() => percent(cls.usedrawbytes, cls.totalbytes).toFixed(2) + '%'"
          stroke-color="#52c41a"
          size="small"
          style="width:95%; float: left" />
        <br/>
        <div class="ceph-caption">
          {{ bytes(cls.usedrawbytes) }} {{ $t('label.used') }} | {{ bytes(cls.totalbytes) }} {{ $t('label.total') }}
        </div>
        <div class="ceph-bar-label">{{ $t('label.ceph.committed') }}</div>
        <a-progress
          status="active"
          :percent="Math.min(100, percent(cls.committedbytes, cls.totalbytes))"
          :format="() => percent(cls.committedbytes, cls.totalbytes).toFixed(2) + '%'"
          :stroke-color="committedColour(percent(cls.committedbytes, cls.totalbytes))"
          size="small"
          style="width:95%; float: left" />
        <br/>
        <div class="ceph-caption">
          {{ bytes(cls.committedbytes) }} {{ $t('label.ceph.committed').toLowerCase() }} | {{ bytes(cls.totalbytes) }} {{ $t('label.total') }}
        </div>
        <div v-if="expanded[report.zoneid + cls.name]" class="ceph-detail">
          <table>
            <tr>
              <th>{{ $t('label.ceph.tier') }}</th>
              <th>{{ $t('label.ceph.provisioned') }}</th>
              <th>{{ $t('label.ceph.factor') }}</th>
              <th>{{ $t('label.ceph.stored') }}</th>
              <th>{{ $t('label.ceph.max.avail') }}</th>
            </tr>
            <tr v-for="tier in (cls.tier || [])" :key="tier.cephpool">
              <td :title="tier.storagepools">{{ tier.cephpool }}</td>
              <td>{{ bytes(tier.provisionedbytes) }}</td>
              <td>{{ tier.factor ? '× ' + tier.factor.toFixed(2) : '-' }}</td>
              <td>{{ bytes(tier.storedbytes) }}</td>
              <td>{{ bytes(tier.maxavailbytes) }}</td>
            </tr>
            <tr>
              <td>{{ $t('label.ceph.other.raw') }}</td>
              <td colspan="4">{{ bytes(cls.otherrawbytes) }} raw</td>
            </tr>
          </table>
        </div>
      </div>
      <div v-for="pool in (report.otherpool || [])" :key="report.zoneid + pool.id" class="ceph-class">
        <strong>{{ pool.name }}</strong>
        <a-progress
          status="active"
          :percent="percent(pool.usedbytes, pool.totalbytes)"
          :format="() => percent(pool.usedbytes, pool.totalbytes).toFixed(2) + '%'"
          stroke-color="#52c41a"
          size="small"
          style="width:95%; float: left" />
        <br/>
        <div class="ceph-caption">
          {{ bytes(pool.usedbytes) }} {{ $t('label.used') }} | {{ bytes(pool.totalbytes) }} {{ $t('label.total') }} | {{ bytes(pool.allocatedbytes) }} {{ $t('label.allocated') }}
        </div>
      </div>
      <div class="ceph-note">
        <span v-if="report.collected">{{ $t('label.ceph.collected') }} {{ $toLocaleDate(report.collected) }}</span>
        <span v-if="report.error" class="ceph-error"> — {{ report.error }}</span>
        <span v-if="report.unmappedpools" class="ceph-error"> — {{ $t('label.ceph.unmapped') }} {{ report.unmappedpools }}</span>
      </div>
    </div>
  </div>
</template>

<script>
export default {
  name: 'CephCapacityRows',
  props: {
    reports: {
      type: Array,
      required: true
    }
  },
  data () {
    return {
      expanded: {}
    }
  },
  methods: {
    toggle (key) {
      this.expanded[key] = !this.expanded[key]
    },
    percent (value, total) {
      if (!total) {
        return 0
      }
      return 100.0 * (value || 0) / total
    },
    committedColour (pct) {
      if (pct >= 90) {
        return '#f5222d'
      }
      if (pct >= 80) {
        return '#fa8c16'
      }
      return '#1890ff'
    },
    bytes (value) {
      const gib = (value || 0) / (1024 * 1024 * 1024.0)
      if (gib >= 1024.0) {
        return (gib / 1024.0).toFixed(2) + ' TiB'
      }
      return gib.toFixed(2) + ' GiB'
    }
  }
}
</script>

<style lang="less" scoped>
.ceph-zone {
  font-weight: bold;
  margin-top: 6px;
}
.ceph-class {
  margin-bottom: 6px;
}
.ceph-class-title {
  cursor: pointer;
}
.ceph-toggle {
  padding: 0 4px;
  height: auto;
}
.ceph-bar-label {
  font-size: 12px;
  opacity: 0.75;
}
.ceph-caption {
  text-align: center;
}
.ceph-detail {
  font-size: 12px;
  margin: 4px 0 8px 0;
  table {
    width: 100%;
  }
  th, td {
    padding: 1px 4px;
    text-align: right;
  }
  th:first-child, td:first-child {
    text-align: left;
  }
}
.ceph-note {
  font-size: 11px;
  opacity: 0.7;
  text-align: center;
  margin-bottom: 8px;
}
.ceph-error {
  color: #f5222d;
}
</style>
