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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Finds the lab's target from a run: run, then job, then lab, then {@code TargetCatalog.find(lab.targetId)}. The catalogue belongs to the restore lane,
 * so it is optional here; without it a lane call fails with a message that says what is missing.
 */
public class TargetResolver {
    @Inject
    private RlStore store;
    @Autowired(required = false)
    private List<TargetCatalog> catalogs = new ArrayList<>();

    public TargetResolver() {
    }

    public TargetResolver(RlStore store, List<TargetCatalog> catalogs) {
        this.store = store;
        this.catalogs = catalogs;
    }

    public Lab labOfRun(long runId) {
        Run run = store.findRun(runId);
        if (run == null) {
            throw new CloudRuntimeException("Run " + runId + " does not exist");
        }
        return labOfJob(run.jobId);
    }

    public Lab labOfJob(long jobId) {
        Job job = store.findJob(jobId);
        if (job == null) {
            throw new CloudRuntimeException("Verification job " + jobId + " does not exist");
        }
        Lab lab = store.findLab(job.labId);
        if (lab == null) {
            throw new CloudRuntimeException("Lab " + job.labId + " of job " + job.name + " does not exist");
        }
        return lab;
    }

    public TargetRef targetOfRun(long runId) {
        return target(labOfRun(runId));
    }

    public TargetRef target(Lab lab) {
        if (lab.targetId == null) {
            throw new CloudRuntimeException("Lab " + lab.name + " has no target");
        }
        return byId(lab.targetId);
    }

    public TargetRef byId(long targetId) {
        if (catalogs == null || catalogs.isEmpty()) {
            throw new CloudRuntimeException("No target catalogue is installed (the restore lane owns targets)");
        }
        for (TargetCatalog c : catalogs) {
            TargetRef t = c.find(targetId);
            if (t != null) {
                return t;
            }
        }
        throw new CloudRuntimeException("Target " + targetId + " does not exist");
    }
}
