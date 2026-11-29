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
import static org.junit.Assert.assertThrows;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Explicit disposable-database smoke check, not part of the default unit suite. */
public final class PlanDatabaseProbe {
    private PlanDatabaseProbe() { }
    private static String resource(String path) throws Exception {
        try(var in=PlanDatabaseProbe.class.getResourceAsStream(path)) { return new String(in.readAllBytes(),StandardCharsets.UTF_8); }
    }
    public static void main(String[] args) throws Exception {
        int port=Integer.parseInt(args[0]); if(port<1024 || port>65535) { throw new IllegalArgumentException(); }
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:"+port+"/hvmig_synthetic?permitMysqlScheme", "root", ""); var s=c.createStatement()) {
            for(String script:List.of("schema.sql","schema.sql","/fixtures/plan-database.sql")) {
                for(String statement:resource(script).replaceAll("(?m)^--.*$","").split(";")) { if(!statement.isBlank()) {s.execute(statement);} }
            }
            Map<?,?> envelope=new ObjectMapper().readValue(resource("/fixtures/engine-inspect-v1.2.json"),Map.class);
            Map<?,?> detail=(Map<?,?>)((Map<?,?>)envelope.get("result")).get("vm");
            // The packaged fixture's local VHDX lacks a CloudStack CSV identity. Simulate a verified CSV source.
            Map disk=(Map)((List<?>)detail.get("disks")).get(0); disk.put("path","C:\\ClusterStorage\\vDisk1\\Test\\root.vhdx");
            CandidateResponse vm=new CandidateResponse(); vm.inCloudStack=true;vm.sourceGuid=(String)detail.get("vm_id");vm.cloudStackVmId="00000000-0000-0000-0000-000000000004";vm.accountUuid="00000000-0000-0000-0000-000000000001";vm.serviceOfferingUuid="00000000-0000-0000-0000-000000000002";
            CandidateDetails.join(c,"7d2a3e50-16a2-4b28-9af1-3d7f3f57a11a",vm,detail); assertEquals("00000000-0000-0000-0000-000000000007",vm.disks.get(0).get("volumeUuid"));assertEquals("00000000-0000-0000-0000-000000000008",vm.nics.get(0).get("networkUuid"));
            // v1 refuses a guest whose CloudStack network is not L2, with its own exception (the catalog turns it into a clear blocker).
            s.execute("UPDATE networks SET guest_type='Shared'"); CandidateResponse shared=new CandidateResponse(); shared.inCloudStack=true;shared.sourceGuid=vm.sourceGuid;shared.cloudStackVmId=vm.cloudStackVmId;shared.accountUuid=vm.accountUuid;shared.serviceOfferingUuid=vm.serviceOfferingUuid;
            assertThrows(CandidateDetails.NonL2NetworkException.class,()->CandidateDetails.join(c,"7d2a3e50-16a2-4b28-9af1-3d7f3f57a11a",shared,detail)); s.execute("UPDATE networks SET guest_type='L2'");
            // Identity matching: a guest the extension deployed (random VMID, name = CloudStack instance name) is Managed, never unmanaged.
            String clusterUuid="00000000-0000-0000-0000-0000000000c1"; String guid="5253df13-2333-46a8-9b86-9ae32758bfcb";
            CandidateResponse none=new CandidateResponse(); none.sourceGuid=guid; none.blockers=new java.util.ArrayList<>(); CandidateCatalog.matchCloudStack(c,clusterUuid,none,"unrelated"); assertEquals(false,none.inCloudStack);
            CandidateResponse byName=new CandidateResponse(); byName.sourceGuid=guid; byName.blockers=new java.util.ArrayList<>(); CandidateCatalog.matchCloudStack(c,clusterUuid,byName,"i-2-1-VM"); assertEquals(true,byName.inCloudStack); assertEquals("00000000-0000-0000-0000-000000000004",byName.cloudStackVmId); assertEquals(List.of(),byName.blockers);
            s.execute("INSERT INTO vm_instance_details VALUES(1,'External:proxmox_vmid','"+CandidateCatalog.extensionVmid(guid)+"')");
            CandidateResponse byDerived=new CandidateResponse(); byDerived.sourceGuid=guid; byDerived.blockers=new java.util.ArrayList<>(); CandidateCatalog.matchCloudStack(c,clusterUuid,byDerived,"other"); assertEquals(true,byDerived.inCloudStack);
            CandidateResponse both=new CandidateResponse(); both.sourceGuid=guid; both.blockers=new java.util.ArrayList<>(); CandidateCatalog.matchCloudStack(c,clusterUuid,both,"i-2-1-VM"); assertEquals(true,both.inCloudStack); assertEquals(List.of(),both.blockers);
            CandidateResponse elsewhere=new CandidateResponse(); elsewhere.sourceGuid=guid; elsewhere.blockers=new java.util.ArrayList<>(); CandidateCatalog.matchCloudStack(c,"00000000-0000-0000-0000-0000000000c2",elsewhere,"i-2-1-VM"); assertEquals(1,elsewhere.blockers.size()); assertEquals(false,elsewhere.inCloudStack);
            s.execute("DELETE FROM vm_instance_details");
            assertThrows(IllegalArgumentException.class,()->TargetCatalog.sourceTier(c,1,"other-raw-tag"));
            var offerings=TargetCatalog.offerings(c,1,TargetCatalog.poolTier(c,1)); assertEquals(1,offerings.size());
            TargetResponse target=new TargetResponse(); target.bridges=List.of("vmbr2");target.temporaryStorage=List.of("temp");target.storages=List.of(Map.of("uuid","00000000-0000-0000-0000-000000000005","storageId","rbd","tier","STANDARD_SSD","freeBytes",4294967296L,"offerings",offerings));
            Map<String,Object> a=new HashMap<>(Map.of("tempStorage","temp","targetName","test-vm","targetVmid",900,"cpu",2,"memoryMiB",1024,"os","win10","networkChoices",Map.of("00155d010203","00000000-0000-0000-0000-000000000008"),"diskChoices",Map.of("IDE:0:0","00000000-0000-0000-0000-000000000005/00000000-0000-0000-0000-000000000006")));
            for(String field:List.of("balloon","qgaEnabled","restoreIp","networkVirtio","storageVirtio","windowsReady","pathsConfirmed")) { a.put(field,false); }
            a.put("pathsConfirmed",true);a.put("windowsReady",true);var frozen=PlanCatalog.placement(c,vm,a,"00000000-0000-0000-0000-000000000003");
            var wire=PlanCatalog.answers(vm,target,a,UUID.fromString("00000000-0000-0000-0000-00000000000b"),frozen); assertEquals(List.of(Map.of("disk_id","IDE:0:0","source_tier","Standard SSD","destination_tier","Standard SSD","destination_storage","rbd")),wire.get("disk_tiers"));
            var wireFixture=new ObjectMapper().readValue(resource("/fixtures/synthetic-inventory-request.json"),Map.class);
            Map binding=(Map)wireFixture.get("args"); var preview=PlanCatalog.engineArgs(binding,vm.sourceGuid,wire);
            java.nio.file.Files.writeString(java.nio.file.Path.of("target/synthetic-plan-args.json"),new ObjectMapper().writeValueAsString(preview));
            s.execute("UPDATE networks SET account_id=2"); assertThrows(IllegalArgumentException.class,()->PlanCatalog.placement(c,vm,a,"00000000-0000-0000-0000-000000000003"));
            String first=UUID.randomUUID().toString(); PlanCatalog.reserve(c,first,"7d2a3e50-16a2-4b28-9af1-3d7f3f57a11a",vm,"00000000-0000-0000-0000-00000000000a","00000000-0000-0000-0000-000000000003",900,new ObjectMapper().writeValueAsString(frozen),"synthetic");
            assertThrows(java.sql.SQLException.class,()->PlanCatalog.reserve(c,UUID.randomUUID().toString(),"7d2a3e50-16a2-4b28-9af1-3d7f3f57a11a",vm,"00000000-0000-0000-0000-00000000000a","00000000-0000-0000-0000-000000000003",900,"{}","synthetic"));
            assertEquals("create_unconfirmed",PlanCatalog.query(c,"SELECT phase FROM hvmig_job WHERE uuid=?",first));assertEquals("1",PlanCatalog.query(c,"SELECT COUNT(*) FROM hvmig_job_event"));
            // Orchestrator reads: the saved job row, the plan's disk moves and the target host, on the same relations the plan used.
            s.execute("INSERT INTO disk_offering(id,uuid) SELECT 99,'00000000-0000-0000-0000-0000000000d1' FROM dual WHERE NOT EXISTS (SELECT 1 FROM disk_offering WHERE id=99)");
            s.execute("UPDATE hvmig_job SET plan_json='{\"disks\":[{\"sourceDiskId\":\"IDE:0:0\",\"volumeUuid\":\"00000000-0000-0000-0000-000000000007\",\"offeringUuid\":\"00000000-0000-0000-0000-0000000000d1\"}]}' WHERE uuid='"+first+"'");
            var saved=MigrationOrchestrator.load(c,first,true); assertEquals(first,saved.uuid); assertEquals(null,saved.recordState); assertEquals(900,saved.vmid);
            var moves=MigrationOrchestrator.request(c,saved,"00000000-0000-0000-0000-000000000004",1,0,false,null);
            assertEquals(99L,(long)moves.volumes.get(0).targetDiskOfferingId); assertEquals(null,moves.volumes.get(0).providerDisk);
            assertEquals("scsi0",MigrationOrchestrator.request(c,saved,"00000000-0000-0000-0000-000000000004",1,900,true,Map.of("IDE:0:0","scsi0")).volumes.get(0).providerDisk);
            assertThrows(IllegalStateException.class,()->MigrationOrchestrator.request(c,saved,"00000000-0000-0000-0000-000000000004",1,900,true,Map.of()));
            System.out.println("PASS: repeated schema, managed disk/NIC joins, exact tier and offerings, tenant denial, durable ambiguous claim, duplicate refusal, orchestrator job load and volume moves");
        }
    }
}
