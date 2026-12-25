package fshmn.lab.server;

import fshmn.lab.model.User;
import fshmn.lab.server.security.Session;

/** Konteksti i një kërkese: sesioni (nëse ka) dhe adresa e klientit. */
public record RequestContext(Session session, String remoteAddress) {
    public User user() {
        return session == null ? null : session.user();
    }
}
