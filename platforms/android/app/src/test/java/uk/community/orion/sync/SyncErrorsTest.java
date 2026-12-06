package uk.community.orion.sync;

import static org.junit.Assert.*;
import org.junit.Test;

public class SyncErrorsTest {
 @Test public void driveApiDisabled() {
  String b = "{\"error\":{\"code\":403,\"message\":\"Google Drive API has not been used in project 482164824267 before or it is disabled.\",\"errors\":[{\"reason\":\"accessNotConfigured\"}],\"status\":\"PERMISSION_DENIED\",\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}";
  assertEquals(SyncErrors.DRIVE_API_OFF, SyncErrors.drive(403, b));
 }
 @Test public void scopeMissing() {
  String b = "{\"error\":{\"code\":403,\"message\":\"Request had insufficient authentication scopes.\",\"errors\":[{\"reason\":\"insufficientPermissions\"}],\"status\":\"PERMISSION_DENIED\",\"details\":[{\"reason\":\"ACCESS_TOKEN_SCOPE_INSUFFICIENT\"}]}}";
  assertEquals(SyncErrors.SCOPE_MISSING, SyncErrors.drive(403, b));
 }
 @Test public void expiredAndBusyAndUnknown() {
  assertEquals(SyncErrors.EXPIRED, SyncErrors.drive(401, "{\"error\":{\"code\":401,\"status\":\"UNAUTHENTICATED\"}}"));
  assertEquals(SyncErrors.BUSY, SyncErrors.drive(429, "not json"));
  assertEquals(SyncErrors.QUOTA, SyncErrors.drive(403, "{\"error\":{\"errors\":[{\"reason\":\"storageQuotaExceeded\"}]}}"));
  String u = SyncErrors.drive(400, "{\"error\":{\"errors\":[{\"reason\":\"badRequest\"}],\"message\":\"ya29.secret-token-here\"}}");
  assertEquals("Google Drive error 400 (badRequest)", u);
  assertFalse(u.contains("ya29"));
 }
 @Test public void authMessages() {
  assertTrue(SyncErrors.auth("10: DEVELOPER_ERROR").contains("signing key"));
  assertEquals(SyncErrors.NOT_TESTER, SyncErrors.auth("access_denied"));
  assertEquals(SyncErrors.BAD_CLIENT, SyncErrors.auth("invalid_client"));
  assertEquals(SyncErrors.EXPIRED, SyncErrors.auth("invalid_grant"));
  assertEquals(SyncErrors.SCOPE_MISSING, SyncErrors.auth(SyncErrors.SCOPE_MISSING));
  assertEquals(SyncErrors.DRIVE_API_OFF, SyncErrors.auth(SyncErrors.DRIVE_API_OFF));
 }
 @Test public void scopeCheck() {
  assertTrue(SyncErrors.hasDriveScope(java.util.Arrays.asList("https://www.googleapis.com/auth/drive.appdata")));
  assertFalse(SyncErrors.hasDriveScope(java.util.Arrays.asList("openid")));
  assertTrue(SyncErrors.hasDriveScope(null));
 }
}
