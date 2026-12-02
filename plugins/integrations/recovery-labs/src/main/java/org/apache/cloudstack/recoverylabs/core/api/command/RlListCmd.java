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
package org.apache.cloudstack.recoverylabs.core.api.command;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.api.BaseListCmd;
import org.apache.cloudstack.api.BaseResponse;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;

/** Base of the list commands. A list must name its response after the command, or the serialiser files it under the key "null" and the UI shows no data. */
public abstract class RlListCmd extends BaseListCmd {

    protected <T extends BaseResponse> void respond(List<T> all) {
        int start = getStartIndex() == null ? 0 : (int) Math.min(getStartIndex(), all.size());
        int size = getPageSizeVal() == null ? all.size() : (int) (long) getPageSizeVal();
        int end = Math.min(all.size(), start + Math.max(size, 0));
        ListResponse<T> r = new ListResponse<>();
        r.setResponses(new ArrayList<>(all.subList(start, end)), all.size());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
