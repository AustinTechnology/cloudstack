package org.apache.cloudstack.hyperv.migration;

import java.io.IOException;
import java.util.Map;

/** Resolves a server-owned opaque vault reference to transient in-memory credentials only. */
public interface MigrationCredentialVault {
    record CredentialMaterial(String username, char[] password) implements AutoCloseable {
        @Override public void close() { java.util.Arrays.fill(password, '\0'); }
    }
    CredentialMaterial resolve(String opaqueReference) throws IOException;
    String createReference(String credentialId, String username) throws IOException;
    void deleteReference(String opaqueReference) throws IOException;
    Map<String, Boolean> validateReference(String opaqueReference);
}
