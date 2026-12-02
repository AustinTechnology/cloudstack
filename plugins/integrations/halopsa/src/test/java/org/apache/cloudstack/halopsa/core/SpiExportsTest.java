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
package org.apache.cloudstack.halopsa.core;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Arrays;

import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloSpiExports;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.junit.Test;
import org.mockito.Mockito;

public class SpiExportsTest {
    @Test
    public void theRealTicketServiceWinsOverTheDefaultInEitherOrder() {
        TicketLinks none = new DefaultSpi.NoTicketLinks();
        TicketLinks real = Mockito.mock(TicketLinks.class);
        FeatureModes modes = Mockito.mock(FeatureModes.class);
        HaloSpiExports x = new HaloSpiExports();
        assertNull("empty until HaloPSA publishes", x.ticketLinks());
        x.publish(Arrays.asList(none, real), modes);
        assertSame(real, x.ticketLinks());
        assertSame(modes, x.featureModes());
        x.publish(Arrays.asList(real, none), modes);
        assertSame(real, x.ticketLinks());
        x.publish(Arrays.asList(none), modes);
        assertSame("without the tickets lane the no-op default is published", none, x.ticketLinks());
    }
}
