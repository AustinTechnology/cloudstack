-- Licensed to the Apache Software Foundation (ASF) under one
-- or more contributor license agreements.  See the NOTICE file
-- distributed with this work for additional information
-- regarding copyright ownership.  The ASF licenses this file
-- to you under the Apache License, Version 2.0 (the
-- "License"); you may not use this file except in compliance
-- with the License.  You may obtain a copy of the License at
--
--   http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing,
-- software distributed under the License is distributed on an
-- "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
-- KIND, either express or implied.  See the License for the
-- specific language governing permissions and limitations
-- under the License.

-- Voice pbx tables (DESIGN.md section 1.3, 17). voice_pbx and voice_pbx_extension are core's; the PBX lane adds one table: the last
-- wizard/configure request of a PBX (extensions, numbers, trunk choice; never a secret), so a failed setup resumes and configureVoicePbx
-- can re-apply without the administrator typing it again. Plain CREATE TABLE IF NOT EXISTS, idempotent.

CREATE TABLE IF NOT EXISTS `cloud`.`voice_pbx_spec` (
  `pbx_uuid` varchar(40) NOT NULL,
  `spec_json` mediumtext NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`pbx_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
