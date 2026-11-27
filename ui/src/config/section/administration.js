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

import event from '@/config/section/event'
import project from '@/config/section/project'
import role from '@/config/section/role'
import account from '@/config/section/account'
import domain from '@/config/section/domain'

// Groups the identity/audit pages under one menu entry. Children keep their
// own names, so routes stay at /event, /project, /role, /account and /domain.
// No section-level permission: each child is gated by its own APIs and the
// section hides itself when none are visible.
export default {
  name: 'administration',
  title: 'label.administration',
  icon: 'ControlOutlined',
  children: [
    event,
    project,
    role,
    account,
    domain
  ]
}
