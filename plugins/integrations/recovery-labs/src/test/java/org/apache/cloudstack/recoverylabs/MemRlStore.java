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
package org.apache.cloudstack.recoverylabs;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;

/** An in-memory {@link RlStore}. Like a database it hands out copies, so a test cannot pass by sharing an object with the engine. */
public class MemRlStore implements RlStore {
    private long seq = 100;
    final Map<Long, Source> sources = new TreeMap<>();
    final Map<Long, Lab> labs = new TreeMap<>();
    final Map<Long, Job> jobs = new TreeMap<>();
    final Map<Long, List<JobVm>> jobVms = new TreeMap<>();
    final Map<Long, Run> runs = new TreeMap<>();
    final Map<Long, RunVm> runVms = new TreeMap<>();
    final Map<Long, ResourceRow> resources = new TreeMap<>();
    final List<HistoryRow> history = new ArrayList<>();
    final Map<String, String> alertState = new HashMap<>();
    final Map<Long, Boolean> cancel = new HashMap<>();

    @SuppressWarnings("unchecked")
    static <T> T copy(T o) {
        if (o == null) {
            return null;
        }
        try {
            T c = (T) o.getClass().getDeclaredConstructor().newInstance();
            for (Field f : o.getClass().getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) {
                    f.set(c, f.get(o));
                }
            }
            return c;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private long next() {
        return ++seq;
    }

    // sources
    @Override
    public List<Source> listSources() {
        return sources.values().stream().map(MemRlStore::copy).collect(Collectors.toList());
    }

    @Override
    public Source findSource(long id) {
        return copy(sources.get(id));
    }

    @Override
    public Source findSourceByUuid(String uuid) {
        return sources.values().stream().filter(s -> s.uuid.equals(uuid)).map(MemRlStore::copy).findFirst().orElse(null);
    }

    @Override
    public long insertSource(Source s) {
        s.id = next();
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.now();
        sources.put(s.id, copy(s));
        return s.id;
    }

    @Override
    public void saveSource(Source s) {
        sources.put(s.id, copy(s));
    }

    @Override
    public void deleteSource(long id) {
        sources.remove(id);
    }

    @Override
    public boolean sourceInUse(long id) {
        return jobs.values().stream().anyMatch(j -> j.sourceId == id);
    }

    // labs
    @Override
    public List<Lab> listLabs() {
        return labs.values().stream().map(MemRlStore::copy).collect(Collectors.toList());
    }

    @Override
    public Lab findLab(long id) {
        return copy(labs.get(id));
    }

    @Override
    public Lab findLabByUuid(String uuid) {
        return labs.values().stream().filter(s -> s.uuid.equals(uuid)).map(MemRlStore::copy).findFirst().orElse(null);
    }

    @Override
    public long insertLab(Lab l) {
        l.id = next();
        l.uuid = UUID.randomUUID().toString();
        labs.put(l.id, copy(l));
        return l.id;
    }

    @Override
    public void saveLab(Lab l) {
        labs.put(l.id, copy(l));
    }

    @Override
    public void deleteLab(long id) {
        labs.remove(id);
    }

    @Override
    public boolean labInUse(long id) {
        return jobs.values().stream().anyMatch(j -> j.labId == id);
    }

    // jobs
    @Override
    public List<Job> listJobs() {
        return jobs.values().stream().map(MemRlStore::copy).collect(Collectors.toList());
    }

    @Override
    public Job findJob(long id) {
        return copy(jobs.get(id));
    }

    @Override
    public Job findJobByUuid(String uuid) {
        return jobs.values().stream().filter(s -> s.uuid.equals(uuid)).map(MemRlStore::copy).findFirst().orElse(null);
    }

    @Override
    public long insertJob(Job j) {
        j.id = next();
        j.uuid = UUID.randomUUID().toString();
        jobs.put(j.id, copy(j));
        return j.id;
    }

    @Override
    public void saveJob(Job j) {
        jobs.put(j.id, copy(j));
    }

    @Override
    public void deleteJob(long id) {
        jobs.remove(id);
    }

    @Override
    public List<JobVm> jobVms(long jobId) {
        return jobVms.getOrDefault(jobId, new ArrayList<>()).stream().map(MemRlStore::copy)
                .sorted(Comparator.comparingInt((JobVm v) -> v.bootGroup).thenComparingLong(v -> v.id)).collect(Collectors.toList());
    }

    @Override
    public void replaceJobVms(long jobId, List<JobVm> vms) {
        List<JobVm> stored = new ArrayList<>();
        for (JobVm v : vms) {
            v.id = next();
            v.uuid = UUID.randomUUID().toString();
            v.jobId = jobId;
            stored.add(copy(v));
        }
        jobVms.put(jobId, stored);
    }

    // runs
    @Override
    public long insertRun(Run r) {
        r.id = next();
        r.uuid = UUID.randomUUID().toString();
        if (r.queued == null) {
            r.queued = Instant.now();
        }
        runs.put(r.id, copy(r));
        return r.id;
    }

    @Override
    public Run findRun(long id) {
        Run r = copy(runs.get(id));
        if (r != null && Boolean.TRUE.equals(cancel.get(id))) {
            r.cancelRequested = true;
        }
        return r;
    }

    @Override
    public Run findRunByUuid(String uuid) {
        return runs.values().stream().filter(s -> s.uuid.equals(uuid)).map(r -> findRun(r.id)).findFirst().orElse(null);
    }

    @Override
    public void saveRun(Run r) {
        Run c = copy(r);
        c.cancelRequested = false;
        runs.put(r.id, c);
    }

    @Override
    public void requestCancel(long runId) {
        cancel.put(runId, true);
    }

    @Override
    public void renewLease(long runId, long msid, Instant until) {
        Run r = runs.get(runId);
        if (r != null && r.msid != null && r.msid == msid && !"DONE".equals(r.phase)) {
            r.leaseUntil = until;
        }
    }

    @Override
    public List<Run> listRuns(Long jobId, Long domainId, int limit) {
        return runs.values().stream().filter(r -> (jobId == null || r.jobId == jobId) && (domainId == null || r.domainId == domainId))
                .sorted(Comparator.comparingLong((Run r) -> r.id).reversed()).limit(limit).map(r -> findRun(r.id)).collect(Collectors.toList());
    }

    @Override
    public List<Run> activeRuns() {
        return runs.values().stream().filter(r -> !"DONE".equals(r.phase)).map(r -> findRun(r.id)).collect(Collectors.toList());
    }

    @Override
    public List<Run> terminalRunsWithOpenResources() {
        return runs.values().stream().filter(r -> "DONE".equals(r.phase) && ((r.teardownIncomplete && !r.released) || !openResources(r.id).isEmpty()))
                .map(r -> findRun(r.id)).collect(Collectors.toList());
    }

    @Override
    public long insertRunVm(RunVm v) {
        v.id = next();
        v.uuid = UUID.randomUUID().toString();
        runVms.put(v.id, copy(v));
        return v.id;
    }

    @Override
    public void saveRunVm(RunVm v) {
        runVms.put(v.id, copy(v));
    }

    @Override
    public List<RunVm> runVms(long runId) {
        return runVms.values().stream().filter(v -> v.runId == runId).map(MemRlStore::copy)
                .sorted(Comparator.comparingInt((RunVm v) -> v.bootGroup).thenComparingLong(v -> v.id)).collect(Collectors.toList());
    }

    // resources
    @Override
    public long insertResource(long runId, String kind, String extRef) {
        ResourceRow r = new ResourceRow();
        r.id = next();
        r.runId = runId;
        r.kind = kind;
        r.extRef = extRef;
        r.state = "intended";
        r.created = Instant.now();
        resources.put(r.id, r);
        return r.id;
    }

    @Override
    public void setResourceState(long id, String state, String detail) {
        ResourceRow r = resources.get(id);
        r.state = state;
        r.detail = detail;
    }

    @Override
    public ResourceRow resource(long id) {
        return copy(resources.get(id));
    }

    @Override
    public List<ResourceRow> openResources(long runId) {
        return resources.values().stream().filter(r -> r.runId == runId && !"deleted".equals(r.state)).map(MemRlStore::copy).collect(Collectors.toList());
    }

    // history and alert state
    @Override
    public void addHistory(HistoryRow h) {
        h.id = next();
        history.add(copy(h));
    }

    @Override
    public List<HistoryRow> listHistory(String resourceType, String resourceUuid, int limit) {
        return history.stream().filter(h -> h.resourceType.equals(resourceType) && h.resourceUuid.equals(resourceUuid)).map(MemRlStore::copy)
                .sorted(Comparator.comparingLong((HistoryRow h) -> h.id).reversed()).limit(limit).collect(Collectors.toList());
    }

    @Override
    public String alertState(String key) {
        return alertState.get(key);
    }

    @Override
    public void setAlertState(String key, String state, Instant when) {
        alertState.put(key, state);
    }
}
