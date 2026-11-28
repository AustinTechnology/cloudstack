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
package org.apache.cloudstack.halopsa.provisioning.exec;

/** Creates the customer mapping for a domain the order made. Backed by core's mapping service in the management server. */
public interface MappingAdmin {
    /** True when the domain has a current domain-scope mapping to the client. */
    boolean isMapped(long domainId, long haloClientId);

    /** Maps the domain to the client as {@code customer}, billable, valid from now. */
    void mapDomain(String domainUuid, long haloClientId);
}
