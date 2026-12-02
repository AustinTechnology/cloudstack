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
package org.apache.cloudstack.licensing.windows.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A VM with its licensing OS class, cores, counted products and exemptions */
public class SplaVmResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "VM ID")
    private String id;

    @SerializedName("name")
    @Param(description = "VM name")
    private String name;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("osclass")
    @Param(description = "windows_server, windows_desktop, linux, other or unknown")
    private String osClass;

    @SerializedName("ossource")
    @Param(description = "Which ladder rule decided: override, halo_spla, halo_spla_false, guest_os, guest_os_generic, guest_os_none")
    private String osSource;

    @SerializedName("exemptreason")
    @Param(description = "Set when the legacy halo.billing.spla=false detail exempts the VM")
    private String exemptReason;

    @SerializedName("vcpu")
    @Param(description = "Cores counted for the VM, empty when unknown")
    private Integer vcpu;

    @SerializedName("vcpusource")
    @Param(description = "detail, offering, manifest or unknown")
    private String vcpuSource;

    @SerializedName("state")
    @Param(description = "VM state at the last sample")
    private String state;

    @SerializedName("day")
    @Param(description = "The GMT day these facts are from")
    private String day;

    @SerializedName("hours")
    @Param(description = "Hours sampled that day")
    private Integer hours;

    @SerializedName("gap")
    @Param(description = "True when an hour was missing and filled")
    private Boolean gap;

    @SerializedName("products")
    @Param(description = "Products counted for the VM that day, key and quantity")
    private String products;

    @SerializedName("exemptions")
    @Param(description = "Exemptions that apply to the VM, product and reason")
    private String exemptions;

    @SerializedName("exceptions")
    @Param(description = "Exception codes on the VM that day (unknown_os, desktop_os, unknown_cores, gap)")
    private String exceptions;

    @SerializedName("overridereason")
    @Param(description = "Reason of the class override in force (administrators only)")
    private String overrideReason;

    @SerializedName("overridefrom")
    @Param(description = "First day of the override (administrators only)")
    private String overrideFrom;

    @SerializedName("overrideto")
    @Param(description = "First day the override no longer applies (administrators only)")
    private String overrideTo;

    public SplaVmResponse() {
        setObjectName("splavm");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setOsClass(String v) {
        this.osClass = v;
    }

    public void setOsSource(String v) {
        this.osSource = v;
    }

    public void setExemptReason(String v) {
        this.exemptReason = v;
    }

    public void setVcpu(Integer v) {
        this.vcpu = v;
    }

    public void setVcpuSource(String v) {
        this.vcpuSource = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setDay(String v) {
        this.day = v;
    }

    public void setHours(Integer v) {
        this.hours = v;
    }

    public void setGap(Boolean v) {
        this.gap = v;
    }

    public void setProducts(String v) {
        this.products = v;
    }

    public void setExemptions(String v) {
        this.exemptions = v;
    }

    public void setExceptions(String v) {
        this.exceptions = v;
    }

    public void setOverrideReason(String v) {
        this.overrideReason = v;
    }

    public void setOverrideFrom(String v) {
        this.overrideFrom = v;
    }

    public void setOverrideTo(String v) {
        this.overrideTo = v;
    }

}
