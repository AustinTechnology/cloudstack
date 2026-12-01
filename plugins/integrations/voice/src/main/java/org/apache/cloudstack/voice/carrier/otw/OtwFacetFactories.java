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
package org.apache.cloudstack.voice.carrier.otw;

import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierOrdering;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.carrier.CarrierTeams;

/**
 * Each lane declares one factory bean for its facet in its own Spring context ({@code OtwNumbers}, {@code OtwOrdering}, {@code OtwPorting},
 * {@code OtwTeams}, {@code OtwCdr}); {@link OtwDriver} wires them. Without the split all lanes would edit one driver file.
 */
public final class OtwFacetFactories {
    private OtwFacetFactories() {
    }

    public interface Numbers {
        CarrierNumbers create(OtwSession session);
    }

    public interface Ordering {
        CarrierOrdering create(OtwSession session);
    }

    public interface Porting {
        CarrierPorting create(OtwSession session);
    }

    public interface Teams {
        CarrierTeams create(OtwSession session);
    }

    public interface Cdr {
        CarrierCdr create(OtwSession session);
    }
}
