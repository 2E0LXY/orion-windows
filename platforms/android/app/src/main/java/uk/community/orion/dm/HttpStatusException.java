package uk.community.orion.dm;

import java.io.IOException;

public final class HttpStatusException extends IOException {
 public final int code;
 public HttpStatusException(int code, String url) { super("HTTP " + code); this.code = code; }
 /** Statuses that usually mean a signed/expiring link has gone stale. */
 public boolean looksExpired() { return code == 401 || code == 403 || code == 404 || code == 410; }
 public boolean retryable() { return code == 408 || code == 429 || code >= 500; }
}
