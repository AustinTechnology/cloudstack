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

    // Provider text is untrusted. Refuse an echoed credential before projection, persistence, or logging.
    static void requireNoEcho(Object value, char[] secret) {
        if (value instanceof java.util.Map) {
            ((java.util.Map<?,?>)value).forEach((k,v)-> { requireNoEcho(k,secret); requireNoEcho(v,secret); });
        } else if (value instanceof java.util.List) {
            for(Object v:(java.util.List<?>)value) { requireNoEcho(v,secret); }
        } else if (value instanceof String && secret.length>0) {
            String s=(String)value;
            for(int i=0;i<=s.length()-secret.length;i++) {
                int j=0; while(j<secret.length && s.charAt(i+j)==secret[j]) { j++; }
                if(j==secret.length) { throw new IllegalStateException("Unsafe provider response"); }
            }
        }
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
