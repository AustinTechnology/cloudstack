package org.apache.cloudstack.hyperv.migration;

import java.io.IOException;
import java.util.Map;

/** One versioned bounded JSON request per SSH call. No arbitrary command or caller path. */
public interface MigrationNodeTransport {
    record NodeTarget(String hostname, int port, String sshUser, String credentialReference,
                      String pinnedHostKey, String engineSha256, String fixedCommand) { }
    Map<String, Object> request(NodeTarget target, Map<String, Object> request,
                                MigrationCredentialVault vault) throws IOException;
}
