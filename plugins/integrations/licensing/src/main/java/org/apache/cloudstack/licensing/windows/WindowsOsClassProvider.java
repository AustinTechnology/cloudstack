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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.spi.DefaultOsClassProvider;
import org.apache.cloudstack.licensing.spi.OsClassProvider;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.apache.cloudstack.licensing.spi.VmFact;

/**
 * The OS class ladder (DESIGN 4.2), first match wins and {@code os_source} records the rule:
 * <ol>
 * <li>{@code override}: the dated {@code spla_vm_class} row, set by an administrator;</li>
 * <li>the legacy VM detail {@code halo.billing.spla}: {@code true} is {@code windows_server} ({@code halo_spla}); {@code false} keeps the guest-OS class and,
 * when that is Windows Server, marks the VM exempt from report and bill (reason {@code halo.billing.spla=false}, source {@code halo_spla_false});</li>
 * <li>the CloudStack guest OS ({@link DefaultOsClassProvider#classifyGuestOs}), which also yields {@code unknown} for the two generic adoption types and
 * {@code other} for anything else.</li>
 * </ol>
 * An exemption assignment (core) is not a class: it is applied by the evaluator on top of the class this ladder returns.
 */
public class WindowsOsClassProvider implements OsClassProvider {
    public static final String SOURCE_OVERRIDE = "override";
    public static final String SOURCE_HALO_TRUE = "halo_spla";
    public static final String SOURCE_HALO_FALSE = "halo_spla_false";
    public static final String HALO_DETAIL = "halo.billing.spla";
    public static final String HALO_FALSE_REASON = "halo.billing.spla=false";

    @Inject
    private VmClassStore overrides;

    @Override
    public OsClassification classify(VmFact vm, LocalDate day) {
        OsOverride o = overrides.inForce(day).get(vm.vmId());
        return ladder(o == null ? null : o.osClass, vm.details().get(HALO_DETAIL), vm.guestOsName(), vm.guestOsCategory());
    }

    /** The ladder on plain values (also used to re-classify stored days after an override changes). */
    public static OsClassification ladder(String overrideClass, String haloSpla, String guestOsName, String guestOsCategory) {
        if (overrideClass != null) {
            return new OsClassification(overrideClass, SOURCE_OVERRIDE);
        }
        String halo = haloSpla == null ? "" : haloSpla.trim();
        if (halo.equalsIgnoreCase("true")) {
            return new OsClassification(OsClassification.WINDOWS_SERVER, SOURCE_HALO_TRUE);
        }
        OsClassification guest = DefaultOsClassProvider.classifyGuestOs(guestOsName, guestOsCategory);
        if (halo.equalsIgnoreCase("false") && OsClassification.WINDOWS_SERVER.equals(guest.osClass())) {
            return new OsClassification(OsClassification.WINDOWS_SERVER, SOURCE_HALO_FALSE, HALO_FALSE_REASON);
        }
        return guest;
    }
}
