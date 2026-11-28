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

-- WireGuard remote access VPN columns (fork-only; not wired into the CloudStack upgrade path).
-- Applied idempotently by RemoteAccessVpnManagerImpl at start-up, one statement per line.
CALL `cloud`.`IDEMPOTENT_ADD_COLUMN`('`cloud`.`remote_access_vpn`', '`vpn_type`', 'varchar(32) NOT NULL DEFAULT ''l2tpipsec'' COMMENT ''l2tpipsec or wireguard''');
CALL `cloud`.`IDEMPOTENT_ADD_COLUMN`('`cloud`.`remote_access_vpn`', '`public_key`', 'varchar(64) DEFAULT NULL COMMENT ''WireGuard server public key''');
CALL `cloud`.`IDEMPOTENT_ADD_COLUMN`('`cloud`.`vpn_users`', '`public_key`', 'varchar(64) DEFAULT NULL COMMENT ''WireGuard user public key''');
CALL `cloud`.`IDEMPOTENT_ADD_COLUMN`('`cloud`.`vpn_users`', '`tunnel_index`', 'int unsigned DEFAULT NULL COMMENT ''WireGuard slot in the VPN client range''');
