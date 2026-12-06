package uk.community.orion.sync;

import org.json.JSONArray;
import org.json.JSONObject;

/** Turns Google Drive / OAuth failures into actionable messages. Never echoes tokens or response bodies. */
public final class SyncErrors {
 private SyncErrors() {}

 public static final String DRIVE_API_OFF = "Google Drive API is switched off for the OrionX Google Cloud project (orionx-516519). Owner: enable \"Google Drive API\" in Google Cloud Console, then Sync now.";
 public static final String SCOPE_MISSING = "Google did not grant Drive access. Sign in again and tick the box that lets OrionX see, create and delete its own configuration data in your Google Drive.";
 public static final String EXPIRED = "Google sign-in expired. Sign in again.";
 public static final String NOT_TESTER = "Google blocked sign-in: this Google account is not allowed to use OrionX yet. Owner: add it under Google Auth Platform > Audience > Test users (or publish the app).";
 public static final String BAD_CLIENT = "This OrionX build's Google sign-in is misconfigured (OAuth client rejected).";
 public static final String BUSY = "Google Drive is busy. Sync will retry shortly.";
 public static final String QUOTA = "Your Google Drive storage is full.";

 /** Classify a Drive API error response. */
 public static String drive(int code, String body) {
  String reason = "", status = "", msg = "";
  try {
   JSONObject e = new JSONObject(body).optJSONObject("error");
   if (e != null) {
    status = e.optString("status", "");
    msg = e.optString("message", "");
    JSONArray errs = e.optJSONArray("errors");
    if (errs != null && errs.length() > 0) reason = errs.getJSONObject(0).optString("reason", "");
    JSONArray det = e.optJSONArray("details");
    if (det != null) for (int i = 0; i < det.length(); i++) { String r = det.getJSONObject(i).optString("reason", ""); if (!r.isEmpty()) { reason = reason.isEmpty() ? r : reason + "," + r; } }
   }
  } catch (Exception ignored) { /* non-JSON body */ }
  String all = (reason + " " + status + " " + msg).toLowerCase(java.util.Locale.ROOT);
  if (all.contains("accessnotconfigured") || all.contains("service_disabled") || all.contains("has not been used in project") || all.contains("it is disabled")) return DRIVE_API_OFF;
  if (all.contains("insufficientpermissions") || all.contains("access_token_scope_insufficient") || all.contains("insufficient authentication scopes")) return SCOPE_MISSING;
  if (code == 401) return EXPIRED;
  if (all.contains("storagequotaexceeded")) return QUOTA;
  if (code == 429 || all.contains("ratelimitexceeded") || code >= 500) return BUSY;
  String tag = !reason.isEmpty() ? reason : (!status.isEmpty() ? status : "no detail");
  return "Google Drive error " + code + " (" + tag.replaceAll("[^A-Za-z0-9_,.-]", "") + ")";
 }

 /** Classify an OAuth / Play services failure message. */
 public static String auth(String message) {
  String m = message == null ? "" : message;
  for (String known : new String[]{DRIVE_API_OFF, SCOPE_MISSING, EXPIRED, NOT_TESTER, BAD_CLIENT, BUSY, QUOTA}) if (m.equals(known)) return m;
  if (m.startsWith("Google Drive error ")) return m;
  String l = m.toLowerCase(java.util.Locale.ROOT);
  if (m.contains("10:") || l.contains("developer_error")) return "Google rejected this app (OAuth client not set up for uk.community.orion with this signing key).";
  if (l.contains("access_denied") || l.contains("org_internal") || l.contains("not completed the google verification") || l.contains("16:")) return NOT_TESTER;
  if (l.contains("invalid_client") || l.contains("unauthorized_client")) return BAD_CLIENT;
  if (l.contains("invalid_grant")) return EXPIRED;
  if (m.contains("7:") || l.contains("network")) return "No network.";
  if (l.contains("insufficient") && l.contains("scope")) return SCOPE_MISSING;
  return m.length() > 160 ? m.substring(0, 160) : m;
 }

 public static boolean hasDriveScope(java.util.List<String> granted) {
  if (granted == null) return true; // older Play services: unknown, let Drive report it
  for (String s : granted) if (s != null && s.endsWith("/auth/drive.appdata")) return true;
  return false;
 }
}
