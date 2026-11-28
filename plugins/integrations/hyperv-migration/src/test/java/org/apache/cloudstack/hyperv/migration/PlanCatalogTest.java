// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import java.util.List;
import org.junit.Test;

public class PlanCatalogTest {
    @Test public void userCannotSelectCredentialRecipientsOrSupplyInlineCredentials() {
        for (String name:List.of("hosts","source_id","password","credentials","endpoint","hold_token")) {
            Exception e=assertThrows(IllegalArgumentException.class,()->PlanCatalog.parse("{\""+name+"\":\"fixture-only-secret\"}"));
            assertFalse(e.toString().contains("fixture-only-secret"));
        }
    }
    @Test public void nestedProviderEchoIsRejectedWithoutLeakingValueAndAsyncCommandHasNoSecretInputs() {
        String marker="fixture-only-secret";
        Exception error=assertThrows(IllegalStateException.class,()->MigrationCredentialVault.requireNoEcho(
                java.util.Map.of("vms",List.of(java.util.Map.of("name","prefix-"+marker))),marker.toCharArray()));
        assertFalse(error.toString().contains(marker));
        var params=new java.util.HashSet<String>();
        for(var f:DecideHyperVMigrationJobCmd.class.getDeclaredFields()) {
            var a=f.getAnnotation(org.apache.cloudstack.api.Parameter.class); if(a!=null) { params.add(a.name()); }
        }
        assertEquals(java.util.Set.of("job","decision","answer","expectedrevision"),params);
        assertEquals("Answering a migration decision",new DecideHyperVMigrationJobCmd().getEventDescription());
    }
    @Test public void unwiredGuardNeverAcceptsYes() {
        MigrationRecordGuard.rejectUnwiredAffirmative("no");
        assertThrows(IllegalStateException.class,()->MigrationRecordGuard.rejectUnwiredAffirmative("yes"));
    }
    @Test public void csvAndMacJoinNeverUseBasenameOrOrdinal() {
        assertEquals("vdisk1:hyper-v/guest/root.vhdx",CandidateDetails.csvPath("C:\\ClusterStorage\\vDisk1\\Hyper-V\\Guest\\root.vhdx"));
        assertThrows(IllegalArgumentException.class,()->CandidateDetails.csvPath("C:\\VMs\\Guest\\root.vhdx"));
        assertThrows(IllegalArgumentException.class,()->CandidateDetails.csvPath("C:\\ClusterStorage\\vDisk1\\..\\root.vhdx"));
        assertEquals(CandidateDetails.mac("00:15:5d:01:02:03"),CandidateDetails.mac("00155D010203"));
    }
}
