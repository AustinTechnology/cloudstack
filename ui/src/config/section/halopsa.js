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

import core from '@/config/section/halopsa/core'
import assets from '@/config/section/halopsa/assets'
import billing from '@/config/section/halopsa/billing'
import tickets from '@/config/section/halopsa/tickets'
import provisioning from '@/config/section/halopsa/provisioning'

// Each lane owns exactly one file under section/halopsa/ (an array of child sections) and one folder under views/halopsa/.
export default {
  name: 'halopsa',
  title: 'label.halopsa',
  icon: 'solution-outlined',
  children: [...core, ...assets, ...billing, ...tickets, ...provisioning]
}
