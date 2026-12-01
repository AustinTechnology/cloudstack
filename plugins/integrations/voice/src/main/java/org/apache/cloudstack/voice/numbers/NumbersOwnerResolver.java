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
package org.apache.cloudstack.voice.numbers;

import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.apache.cloudstack.voice.spi.SubjectType;

/**
 * Who may see the History and Jobs of a trunk, a number or a dialplan (core's {@code listVoiceEvents} and {@code listVoiceJobs} ask). A number
 * that is not in the cache yet is addressed as {@code number:<e164>} by jobs of the ordering lane. An unresolved resource is Root Admin only.
 */
public class NumbersOwnerResolver implements ResourceOwnerResolver {
    @Inject
    private NumbersStore store;
    @Inject
    private AssignmentService assignments;

    @Override
    public boolean handles(String resourceType) {
        return "trunk".equals(resourceType) || "number".equals(resourceType) || "dialplan".equals(resourceType) || "ipnd".equals(resourceType);
    }

    @Override
    public Long domainOf(String resourceType, String resourceUuid) {
        Instant now = Instant.now();
        switch (resourceType) {
            case "trunk": {
                TrunkRow t = store.trunkByUuid(resourceUuid);
                return t == null ? null : assignments.resolve(SubjectType.TRUNK, t.key(), now);
            }
            case "number": {
                if (resourceUuid.startsWith("number:")) {
                    return assignments.resolve(SubjectType.DID, resourceUuid.substring("number:".length()), now);
                }
                DidRow d = store.didByUuid(resourceUuid);
                return d == null ? null : assignments.resolve(SubjectType.DID, d.number, now);
            }
            case "dialplan": {
                DialplanRow d = store.dialplanByUuid(resourceUuid);
                return d == null ? null : assignments.resolve(SubjectType.DIALPLAN, d.carrierId, now);
            }
            case "ipnd": {
                IpndRow l = store.ipndByUuid(resourceUuid);
                return l == null ? null : assignments.resolve(SubjectType.IPND_LOCATION, l.carrierId, now);
            }
            default:
                return null;
        }
    }
}
