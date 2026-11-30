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

import java.sql.Connection;
import java.sql.SQLException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.inject.Inject;
import com.cloud.utils.component.PluggableService;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.hyperv.migration.HyperVMigrationService.StorageTier;

/** A plan writes a journal only. No decision/hold capability is exposed by this service. */
public class PlanCatalog implements PluggableService {
    @Inject private CandidateCatalog candidates;
    @Inject private TargetCatalog targets;
    @Inject private NodeCatalog nodes;
    private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    @Override public List<Class<?>> getCommands() { return List.of(CreateHyperVMigrationJobCmd.class); }
    static void check(boolean valid) { if (!valid) { throw new IllegalArgumentException("Refresh inventory and check the plan choices"); } }
    static String tierName(StorageTier tier) { switch(tier) { case STANDARD_SSD: return "Standard SSD"; case PREMIUM_HDD: return "Premium HDD"; default: return "Standard HDD"; } }
    static Map<String,Object> parse(String input) throws Exception {
        check(input!=null && input.length()<32768); Map<String,Object> a=JSON.readValue(input,new TypeReference<Map<String,Object>>() { });
        check(Set.of("cpu","memoryMiB","balloon","os","targetName","targetVmid","tempStorage","resourcePool","qgaEnabled","restoreIp","networkVirtio","storageVirtio","windowsReady","pathsConfirmed","diskChoices","networkChoices","owner","offering","template").containsAll(a.keySet()));
        for(String b:List.of("balloon","qgaEnabled","restoreIp","networkVirtio","storageVirtio","windowsReady","pathsConfirmed")) { check(a.get(b) instanceof Boolean); }
        for(String n:List.of("cpu","memoryMiB","targetVmid")) { check(a.get(n) instanceof Integer && (int)a.get(n)>0); }
        check((int)a.get("memoryMiB")%1024==0 && Set.of("win10","win11","l26").contains(a.get("os")) && a.get("networkChoices") instanceof Map && a.get("diskChoices") instanceof Map);
        return a;
    }
    static String query(Connection c,String sql,Object... args) throws SQLException {
        try(var q=c.prepareStatement(sql)) { for(int i=0;i<args.length;i++) { q.setObject(i+1,args[i]); }
            try(var r=q.executeQuery()) { check(r.next()); String result=r.getString(1); check(result!=null && !r.next()); return result; }
        }
    }
    static Map<String,Object> placement(Connection c,CandidateResponse vm,Map<String,Object> a,String host) throws SQLException {
        String owner=NodeCatalog.id(vm.inCloudStack?vm.accountUuid:(String)a.get("owner"));
        String offering=NodeCatalog.id(vm.inCloudStack?vm.serviceOfferingUuid:(String)a.get("offering"));
        // Refuse policy types we cannot prove rather than running with root-admin visibility as the tenant.
        String zone=query(c,"SELECT h.data_center_id FROM host h JOIN account a ON a.uuid=? AND a.removed IS NULL AND a.state='enabled' "
                +"JOIN service_offering o ON o.uuid=? AND o.removed IS NULL AND o.state='Active' AND o.system_use=0 AND o.disk_offering_strictness=0 AND COALESCE(o.host_tag,'')='' AND COALESCE(o.gpu_count,0)=0 "
                +"AND (o.cpu IS NULL OR o.cpu=?) AND (o.ram_size IS NULL OR o.ram_size=?) WHERE h.uuid=? AND h.removed IS NULL AND h.status='Up' AND h.resource_state='Enabled' "
                +"AND NOT EXISTS (SELECT 1 FROM service_offering_details d WHERE d.service_offering_id=o.id) "
                +"AND NOT EXISTS (SELECT 1 FROM dedicated_resources d WHERE (d.data_center_id=h.data_center_id OR d.pod_id=h.pod_id OR d.cluster_id=h.cluster_id OR d.host_id=h.id) AND (d.account_id IS NULL OR d.account_id<>a.id))",owner,offering,a.get("cpu"),a.get("memoryMiB"),host);
        Map<String,Object> frozen=new HashMap<>(); frozen.put("owner",owner); frozen.put("serviceOffering",offering);
        if(vm.inCloudStack) {
            query(c,"SELECT id FROM vm_instance i WHERE i.uuid=? AND i.data_center_id=? AND i.removed IS NULL AND i.hypervisor_type='External' AND i.type='User' AND i.backup_offering_id IS NULL AND NOT EXISTS (SELECT 1 FROM affinity_group_vm_map m WHERE m.instance_id=i.id)",vm.cloudStackVmId,zone); frozen.put("cloudStackVm",vm.cloudStackVmId);
        } else {
            String template=NodeCatalog.id((String)a.get("template")); query(c,"SELECT t.id FROM vm_template t JOIN template_zone_ref z ON z.template_id=t.id JOIN account a ON a.uuid=? WHERE t.uuid=? AND z.zone_id=? AND z.removed IS NULL AND t.removed IS NULL AND (t.public=1 OR t.account_id=a.id) AND t.hypervisor_type='External'",owner,template,zone); frozen.put("template",template);
        }
        Map<?,?> picks=(Map<?,?>)a.get("networkChoices"); check(picks.size()==vm.nics.size());
        for(var nic:vm.nics) {
            String network=NodeCatalog.id((String)picks.get(nic.get("mac"))); check(!vm.inCloudStack || network.equals(nic.get("networkUuid")));
            query(c,"SELECT n.id FROM networks n JOIN account a ON a.uuid=? WHERE n.uuid=? AND n.data_center_id=? AND n.removed IS NULL AND n.traffic_type='Guest' AND n.broadcast_uri=? AND n.account_id=a.id",owner,network,zone,"vlan://"+nic.get("vlan")); nic.put("networkUuid",network);
        }
        frozen.put("nics",vm.nics); return frozen;
    }
    static Map<String,Object> answers(CandidateResponse vm,TargetResponse node,Map<String,Object> a,UUID cluster, Map<String,Object> frozen) {
        check(node.bridges.contains("vmbr2") && node.temporaryStorage.contains(a.get("tempStorage"))); Map<String,Object> wire=new HashMap<>();
        wire.put("name", TargetCatalog.label(a.get("targetName"))); wire.put("vmid",a.get("targetVmid")); wire.put("pool",a.get("resourcePool")==null?null:TargetCatalog.label(a.get("resourcePool")));
        wire.put("sizing",Map.of("cpu_count",a.get("cpu"),"memory_gib",(int)a.get("memoryMiB")/1024,"balloon",a.get("balloon")));
        wire.put("temp_storage",a.get("tempStorage")); wire.put("ostype",a.get("os")); wire.put("disk_paths_confirmed",a.get("pathsConfirmed"));
        wire.put("guest_agent",a.get("qgaEnabled")); wire.put("ip_migration",a.get("restoreIp")); wire.put("storage_virtio",a.get("storageVirtio")); wire.put("network_virtio",a.get("networkVirtio")); wire.put("windows_prereqs_confirmed",a.get("windowsReady"));
        Map<?,?> picks=(Map<?,?>)a.get("diskChoices"); check(picks.size()==vm.disks.size()); List<Map<String,Object>> tiers=new ArrayList<>(); Map<UUID,Long> used=new HashMap<>();
        for(var disk:vm.disks) {
            String slot=(String)disk.get("sourceDiskId"); String[] pick=((String)picks.get(slot)).split("/",-1); check(pick.length==2); UUID pool=UUID.fromString(NodeCatalog.id(pick[0])),off=UUID.fromString(NodeCatalog.id(pick[1]));
            StorageTier tier=StorageTier.valueOf((String)disk.get("storageTier")); long bytes=(long)disk.get("sizeBytes"); List<StorageTierMatcher.Choice> choices=new ArrayList<>(); Map<UUID,String> names=new HashMap<>();
            for(var dest:node.storages) {
                var dt=StorageTier.valueOf((String)dest.get("tier")); UUID id=UUID.fromString((String)dest.get("uuid")); names.put(id,(String)dest.get("storageId"));
                for(Object o:(List<?>)dest.get("offerings")) { Map<?,?> offering=(Map<?,?>)o; boolean size=Boolean.TRUE.equals(offering.get("custom")) || bytes==(long)offering.get("bytes");
                    choices.add(new StorageTierMatcher.Choice(id,UUID.fromString((String)offering.get("uuid")),cluster,dt,dt,!a.get("tempStorage").equals(dest.get("storageId")),size,true,(long)dest.get("freeBytes")));
                }
            }
            StorageTierMatcher.select(tier,bytes,cluster,choices,pool,off,used); disk.put("poolUuid",pick[0]); disk.put("offeringUuid",pick[1]); disk.put("destinationStorage",names.get(pool));
            tiers.add(Map.of("disk_id",slot,"source_tier",tierName(tier),"destination_tier",tierName(tier),"destination_storage",names.get(pool)));
        }
        frozen.put("disks",vm.disks); wire.put("disk_tiers",tiers);
        if(vm.nics.stream().anyMatch(n->Boolean.TRUE.equals(n.get("untagged")))) { wire.put("untagged_vlan",(int)CandidateDetails.NATIVE_VLAN); }
        return wire;
    }
    static Map<String,Object> engineArgs(Map<String,Object> binding,String vmId,Map<String,Object> answers) {
        var args=new HashMap<>(binding); args.put("source_vm_id",NodeCatalog.id(vmId)); args.put("answers",answers); args.put("dry_run",true); return args;
    }
    static Map<?,?> call(MigrationNodeTransport.NodeTarget target,MigrationCredentialVault vault,String source,Map<String,Object> args) throws Exception {
        var transport=new PinnedMigrationTransport(); var capabilities=(Map<?,?>)transport.request(target,Map.of("version",1,"op","capabilities"),vault).get("result");
        check(target.engineSha256().equals(capabilities.get("artifact_sha256")) && ((List<?>)capabilities.get("ops")).contains("plan"));
        List<Map<?,?>> out=new ArrayList<>(); try(var credential=vault.winrm(UUID.fromString(source))) {
            credential.useSecret(chars->{
                var result=(Map<?,?>)transport.request(target,Map.of("version",1,"op","plan","args",args,"credentials",Map.of("winrm",Map.of("username",credential.username(),"password",chars))),vault).get("result");
                MigrationCredentialVault.requireNoEcho(result,chars); out.add(result);
            });
        } return out.get(0);
    }
    public PlanResponse plan(String source,String vmId,String access,String host,String input,boolean dry,String digest) {
        SourceCatalog.requireAdmin(); NodeCatalog.id(source); NodeCatalog.id(vmId); NodeCatalog.id(access); NodeCatalog.id(host);
        boolean claimed=false; try {
            Map<String,Object> a=parse(input); var saved=CandidateCatalog.source(source); var target=nodes.target(access,host);
            var binding=new TrustedSourceBinding().inventoryArgs(new TrustedSourceBinding.InventorySelection(source),id->saved.record);
            var matches=candidates.inventory(source,access,host,CandidateCatalog.PLAN_MAX_AGE_MS).stream().filter(v->vmId.equals(v.sourceGuid)).collect(java.util.stream.Collectors.toList()); check(matches.size()==1 && matches.get(0).eligible);
            var vm=matches.get(0); var node=targets.discover(access,host); Map<String,Object> frozen;
            try(var c=JobCatalog.db()) { frozen=placement(c,vm,a,host); }
            var wire=answers(vm,node,a,UUID.fromString(target.credentialReference()),frozen); var args=engineArgs(binding,vmId,wire);
            frozen.put("answers",wire); frozen.put("source",source); frozen.put("vm",vmId); frozen.put("host",host); frozen.put("access",access); frozen.put("engineSha",target.engineSha256());
            try(var resolver=VaultSettings.open()) { var vault=new MigrationCredentialVault(resolver); var preview=call(target,vault,source,args);
                check(Boolean.TRUE.equals(preview.get("dry_run")) && Boolean.TRUE.equals(((Map<?,?>)preview.get("eligibility")).get("eligible")));
                // Bind provider review/warnings to the receipt, but never persist arbitrary provider text.
                List<String> warnings=new ArrayList<>(vm.warnings);
                for(Object warning:(List<?>)preview.get("warnings")) {
                    if (!(warning instanceof String)) { throw new IllegalArgumentException(); }
                    String w=(String)warning;
                    if (w.startsWith("Fewer vCPUs than")) { warnings.add("The target has fewer vCPUs than the source."); }
                    else if (w.startsWith("Less RAM than")) { warnings.add("The target starts with less memory than the source."); }
                    else if (w.startsWith("Windows returns memory only")) { warnings.add("Windows ballooning requires the guest driver and service."); }
                    else if (w.startsWith("E1000 ignores")) { warnings.add("Verify MTU 1500 inside the guest before finalization."); }
                    else { throw new IllegalStateException("Unreviewable engine warning"); }
                }
                frozen.put("warnings",warnings); String json=JSON.writeValueAsString(frozen); String hash=java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(List.of(frozen,args,preview.get("review"),preview.get("warnings")))));
                PlanResponse out=new PlanResponse(); out.review=frozen; out.digest=hash; out.names=names(frozen,host); if(dry) { return out; } check(hash.equals(digest));
                String uuid=UUID.randomUUID().toString(); long key;
                try (Connection c=JobCatalog.db()) { key=reserve(c,uuid,source,vm,access,host,(int)a.get("targetVmid"),json,Long.toString(CallContext.current().getCallingUserId())); }
                claimed=true;
                // Setup edits are now excluded by the durable intent. Refuse any change since validation.
                var current=CandidateCatalog.source(source); check(Objects.equals(current.cluster,saved.cluster) && new TrustedSourceBinding().inventoryArgs(new TrustedSourceBinding.InventorySelection(source),id->current.record).entrySet().stream().allMatch(e->Objects.equals(args.get(e.getKey()),e.getValue())));
                var now=nodes.target(access,host); check(now.pinnedHostKey().equals(target.pinnedHostKey()) && now.hostname().equals(target.hostname()) && now.engineSha256().equals(target.engineSha256()) && now.credentialReference().equals(target.credentialReference()));
                args.put("dry_run",false); var created=call(target,vault,source,args); String engine=NodeCatalog.id((String)created.get("job"));
                check("planned".equals(created.get("phase")) && Integer.valueOf(0).equals(created.get("revision")) && "prepare".equals(((Map<?,?>)created.get("pending_decision")).get("decision")));
                try(var c=JobCatalog.db()) { c.setAutoCommit(false); try(var q=c.prepareStatement("UPDATE hvmig_job SET engine_job_id=?,phase='planned',pending_record_op=NULL,pending_decision=NULL,requires_hold=0,updated=NOW() WHERE id=? AND pending_record_op='create'")) {
                    q.setString(1,engine);q.setLong(2,key); check(q.executeUpdate()==1); JobCatalog.event(c,key,"created","Plan recorded. Preparation requires a separate decision.","engine"); c.commit();
                } catch(Exception e) { c.rollback(); throw e; } }
                out.id=uuid; return out;
            }
        } catch(Exception e) {
            // Operator diagnostics only: exception type and throw site, never the message (it may carry provider text) or arguments.
            StackTraceElement[] frames = e.getStackTrace(); String at = frames.length == 0 ? "" : frames[0] + (frames.length > 1 ? " <- " + frames[1] : "");
            org.apache.logging.log4j.LogManager.getLogger(PlanCatalog.class).warn("Hyper-V migration plan refused: {}{} at {}", e.getClass().getSimpleName(), e instanceof EngineRefusal ? " code=" + ((EngineRefusal) e).code() : "", at);
            throw new IllegalStateException(claimed?"Creation outcome is uncertain. Check the job history; do not retry.":"Plan not accepted. Check eligibility, selections, existing jobs and the dry-run receipt."); }
    }
    /** Display names for the UUIDs of a reviewed plan (not part of the frozen plan or its digest). */
    static Map<String,String> names(Map<String,Object> frozen,String host) {
        List<String> ids=new ArrayList<>(List.of(host)); ids.add((String)frozen.get("owner")); ids.add((String)frozen.get("serviceOffering")); ids.add((String)frozen.get("template")); ids.add((String)frozen.get("cloudStackVm"));
        for(Object disk:((List<?>)frozen.get("disks"))) { ids.add((String)((Map<?,?>)disk).get("poolUuid")); ids.add((String)((Map<?,?>)disk).get("offeringUuid")); ids.add((String)((Map<?,?>)disk).get("sourcePoolUuid")); }
        for(Object nic:((List<?>)frozen.get("nics"))) { ids.add((String)((Map<?,?>)nic).get("networkUuid")); }
        try(var c=JobCatalog.db()) { return NameResolver.resolve(c,ids); } catch(SQLException e) { return Map.of(); }
    }
    static long reserve(Connection c,String uuid,String source,CandidateResponse vm,String access,String host,int vmid,String json,String actor) throws SQLException {
        c.setAutoCommit(false); try {
            try(var q=c.prepareStatement("INSERT INTO hvmig_create_claim(vm_guid,job_uuid) VALUES(?,?)")) { q.setString(1,vm.sourceGuid);q.setString(2,uuid);q.executeUpdate(); }
            String sql="INSERT INTO hvmig_job(uuid,engine_job_id,source_id,node_id,source_vm_guid,cloudstack_vm_id,target_cluster_uuid,target_node,target_vmid,phase,pending_record_op,plan_json,created_by,created,updated) SELECT ?,?,s.id,n.id,?,v.id,n.cluster_uuid,?,?,'create_unconfirmed','create',?,?,NOW(),NOW() FROM hvmig_source s JOIN hvmig_node_access n ON n.uuid=? AND n.removed IS NULL LEFT JOIN vm_instance v ON v.uuid=? AND v.removed IS NULL WHERE s.uuid=? AND s.removed IS NULL";
            try(var q=c.prepareStatement(sql)) { Object[] values={uuid,"pending:"+uuid,vm.sourceGuid,host,vmid,json,actor,access,vm.cloudStackVmId,source}; for(int i=0;i<values.length;i++) {q.setObject(i+1,values[i]);} check(q.executeUpdate()==1); }
            try(var q=c.prepareStatement("UPDATE hvmig_job SET source_vm_name=? WHERE uuid=?")) { q.setString(1,vm.name); q.setString(2,uuid); q.executeUpdate(); }
            long id=Long.parseLong(query(c,"SELECT id FROM hvmig_job WHERE uuid=?",uuid)); JobCatalog.event(c,id,"create_intent","Job requested. An unconfirmed result requires reconciliation; never replay it.",actor); c.commit(); return id;
        } catch(Exception e) { c.rollback(); throw e; }
    }
}
