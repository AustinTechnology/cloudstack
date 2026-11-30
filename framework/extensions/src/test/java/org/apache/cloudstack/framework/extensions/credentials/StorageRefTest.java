// Licensed to the Apache Software Foundation (ASF) under the Apache License, Version 2.0.
package org.apache.cloudstack.framework.extensions.credentials;

import org.apache.cloudstack.framework.extensions.vo.ExtensionDetailsVO;
import org.apache.cloudstack.framework.extensions.vo.ExtensionResourceMapDetailsVO;
import org.junit.Assert;
import org.junit.Test;

public class StorageRefTest {
    @Test public void bothDetailTypesRejectInlineAndWrongKindValues() {
        String ref = "hvmigrate/11111111-1111-4111-8111-111111111111/winrm";
        String key = "winrm_credential_ref";
        ExtensionDetailsVO detail = new ExtensionDetailsVO(1L, key, ref);
        ExtensionResourceMapDetailsVO mapping = new ExtensionResourceMapDetailsVO(1L, key, ref, false);
        Assert.assertThrows(IllegalArgumentException.class, () -> detail.setValue("inline"));
        Assert.assertThrows(IllegalArgumentException.class, () -> mapping.setValue(ref.replace("winrm", "ssh")));
        Assert.assertEquals(ref, detail.getValue());
        Assert.assertEquals(ref, mapping.getValue());
        Assert.assertThrows(IllegalArgumentException.class, () -> new ExtensionDetailsVO(1L, key, "inline", false));
        Assert.assertThrows(IllegalArgumentException.class, () -> new ExtensionResourceMapDetailsVO(1L, key, "inline"));
    }
}
