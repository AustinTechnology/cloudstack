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
package org.apache.cloudstack.recoverylabs.core;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;

/**
 * Persistence of the core tables (the DAO layer). {@link JdbcRlStore} is the production implementation, over plain JDBC like the other fork plugins;
 * the engine and the manager depend only on this interface, so both are tested against an in-memory copy.
 */
public interface RlStore {
    // sources
    List<Source> listSources();

    Source findSource(long id);

    Source findSourceByUuid(String uuid);

    long insertSource(Source s);

    void saveSource(Source s);

    void deleteSource(long id);

    boolean sourceInUse(long id);

    // labs
    List<Lab> listLabs();

    Lab findLab(long id);

    Lab findLabByUuid(String uuid);

    long insertLab(Lab l);

    void saveLab(Lab l);

    void deleteLab(long id);

    boolean labInUse(long id);

    // jobs
    List<Job> listJobs();

    Job findJob(long id);

    Job findJobByUuid(String uuid);

    long insertJob(Job j);

    void saveJob(Job j);

    void deleteJob(long id);

    List<JobVm> jobVms(long jobId);

    /** Replaces the job's VM rows. */
    void replaceJobVms(long jobId, List<JobVm> vms);

    // runs
    long insertRun(Run r);

    Run findRun(long id);

    Run findRunByUuid(String uuid);

    /** Writes every field of the run except {@code cancel_requested}, which only {@link #requestCancel} changes (so a stale copy never clears it). */
    void saveRun(Run r);

    void requestCancel(long runId);

    /** Extends the lease of a run this server owns, without touching any other column. */
    void renewLease(long runId, long msid, Instant until);

    /** Newest first. Null filters match everything. */
    List<Run> listRuns(Long jobId, Long domainId, int limit);

    /** Runs whose phase is not DONE, oldest first. */
    List<Run> activeRuns();

    /** Terminal runs that still have a non-deleted resource row, or an incomplete teardown an admin has not released, oldest first. */
    List<Run> terminalRunsWithOpenResources();

    long insertRunVm(RunVm v);

    void saveRunVm(RunVm v);

    List<RunVm> runVms(long runId);

    // resources
    long insertResource(long runId, String kind, String extRef);

    void setResourceState(long id, String state, String detail);

    ResourceRow resource(long id);

    /** Rows of the run whose state is not {@code deleted}, in creation order. */
    List<ResourceRow> openResources(long runId);

    // history and alert state
    void addHistory(HistoryRow h);

    List<HistoryRow> listHistory(String resourceType, String resourceUuid, int limit);

    String alertState(String key);

    void setAlertState(String key, String state, Instant when);
}
