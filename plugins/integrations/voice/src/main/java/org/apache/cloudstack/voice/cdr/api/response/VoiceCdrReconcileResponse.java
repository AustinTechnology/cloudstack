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
package org.apache.cloudstack.voice.cdr.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One OTW invoice checked against the CDRs */
public class VoiceCdrReconcileResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID")
    private String id;

    @SerializedName("invoice")
    @Param(description = "OTW invoice number")
    private String invoice;

    @SerializedName("invoicedate")
    @Param(description = "Invoice date")
    private String invoiceDate;

    @SerializedName("periodfrom")
    @Param(description = "First call on the invoice (UTC)")
    private Date periodFrom;

    @SerializedName("periodto")
    @Param(description = "Last call on the invoice (UTC)")
    private Date periodTo;

    @SerializedName("invoicerows")
    @Param(description = "Calls on the invoice")
    private Integer invoiceRows;

    @SerializedName("presentrows")
    @Param(description = "Of those, already held")
    private Integer presentRows;

    @SerializedName("insertedrows")
    @Param(description = "Missed calls inserted (billed as true-ups)")
    private Integer insertedRows;

    @SerializedName("insertedinclosed")
    @Param(description = "Inserted calls that fall in a period already billed (true-up in the next period)")
    private Integer insertedInClosedPeriods;

    @SerializedName("extrarows")
    @Param(description = "Calls held in the invoice window that the invoice lacks")
    private Integer extraRows;

    @SerializedName("invoicetotal")
    @Param(description = "Invoice usage total (invoice debit less recurring charges), inc GST")
    private String invoiceTotal;

    @SerializedName("cdrtotal")
    @Param(description = "Sum of the invoice CDR prices, inc GST")
    private String cdrTotal;

    @SerializedName("state")
    @Param(description = "fetched, reconciled, mismatch or accepted")
    private String state;

    @SerializedName("detail")
    @Param(description = "What differs")
    private String detail;

    @SerializedName("acceptreason")
    @Param(description = "Why an admin accepted a mismatch")
    private String acceptReason;

    @SerializedName("created")
    @Param(description = "When it was checked")
    private Date created;

    public VoiceCdrReconcileResponse() {
        setObjectName("voicecdrreconcile");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setInvoice(String v) {
        this.invoice = v;
    }

    public void setInvoiceDate(String v) {
        this.invoiceDate = v;
    }

    public void setPeriodFrom(Date v) {
        this.periodFrom = v;
    }

    public void setPeriodTo(Date v) {
        this.periodTo = v;
    }

    public void setInvoiceRows(Integer v) {
        this.invoiceRows = v;
    }

    public void setPresentRows(Integer v) {
        this.presentRows = v;
    }

    public void setInsertedRows(Integer v) {
        this.insertedRows = v;
    }

    public void setInsertedInClosedPeriods(Integer v) {
        this.insertedInClosedPeriods = v;
    }

    public void setExtraRows(Integer v) {
        this.extraRows = v;
    }

    public void setInvoiceTotal(String v) {
        this.invoiceTotal = v;
    }

    public void setCdrTotal(String v) {
        this.cdrTotal = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }

    public void setAcceptReason(String v) {
        this.acceptReason = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
