package org.apache.cloudstack.hyperv.migration;

import java.util.Objects;
import java.util.UUID;

import org.apache.cloudstack.framework.extensions.credentials.CredentialRef;
import org.apache.cloudstack.framework.extensions.credentials.OpenBaoCredentialResolver;
import org.apache.cloudstack.framework.extensions.credentials.ResolvedCredential;

/** Read-only adapter. The transport supplies persisted resource identifiers, never paths. */
public final class MigrationCredentialVault {
    private final OpenBaoCredentialResolver resolver;

    public MigrationCredentialVault(OpenBaoCredentialResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver);
    }

    public ResolvedCredential winrm(UUID source) throws OpenBaoCredentialResolver.ResolverException {
        return resolver.resolve(new CredentialRef(source, CredentialRef.Kind.WINRM_PASSWORD));
    }

    public ResolvedCredential smb(UUID source) throws OpenBaoCredentialResolver.ResolverException {
        return resolver.resolve(new CredentialRef(source, CredentialRef.Kind.SMB_PASSWORD));
    }

    public ResolvedCredential ssh(UUID cluster) throws OpenBaoCredentialResolver.ResolverException {
        return resolver.resolve(new CredentialRef(cluster, CredentialRef.Kind.SSH_PRIVATE_KEY));
    }
}
