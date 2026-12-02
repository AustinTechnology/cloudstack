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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.FileServerSnapshotService;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotPolicyResponse;

/**  */
@APICommand(name = "updateFileServerSnapshotPolicy", description = "Sets when scheduled snapshots are taken and how many are kept. A parameter that is left out keeps its value. Older scheduled snapshots beyond the new retention are removed in the background.",
        responseObject = FileServerSnapshotPolicyResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class UpdateFileServerSnapshotPolicyCmd extends BaseCmd {
    @Inject
    private FileServerSnapshotService service;

    @Parameter(name = "fileserverid", type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long fileServerId;

    @Parameter(name = "schedule", type = CommandType.STRING, description = "off, hourly (the given hours) or daily (exactly one hour)")
    private String schedule;

    @Parameter(name = "hours", type = CommandType.STRING, length = 64, description = "Hours of the day 0-23 in the policy time zone, comma separated, e.g. 7,12,17")
    private String hours;

    @Parameter(name = "days", type = CommandType.STRING, length = 40, description = "Days of the week, comma separated, e.g. MON,TUE,WED,THU,FRI")
    private String days;

    @Parameter(name = "timezone", type = CommandType.STRING, length = 64, description = "Time zone of the hours and days, default Australia/Perth")
    private String timezone;

    @Parameter(name = "keephourly", type = CommandType.INTEGER, description = "Keep this many of the newest scheduled snapshots")
    private Integer keepHourly;

    @Parameter(name = "keepdaily", type = CommandType.INTEGER, description = "Also keep the last scheduled snapshot of each of this many days")
    private Integer keepDaily;

    @Parameter(name = "keepweekly", type = CommandType.INTEGER, description = "Also keep the last scheduled snapshot of each of this many weeks")
    private Integer keepWeekly;

    public Long getFileServerId() {
        return fileServerId;
    }

    public String getSchedule() {
        return schedule;
    }

    public String getHours() {
        return hours;
    }

    public String getDays() {
        return days;
    }

    public String getTimezone() {
        return timezone;
    }

    public Integer getKeepHourly() {
        return keepHourly;
    }

    public Integer getKeepDaily() {
        return keepDaily;
    }

    public Integer getKeepWeekly() {
        return keepWeekly;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        FileServerSnapshotPolicyResponse r = service.updatePolicy(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
