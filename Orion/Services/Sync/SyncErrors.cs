using System.Linq;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace Orion.Sync
{
    /// <summary>Same categories and wording as Android SyncErrors. Never echoes tokens or response bodies.</summary>
    internal static partial class SyncErrors
    {
        public const string DriveApiOff = "Google Drive API is switched off for the OrionX Google Cloud project (orionx-516519). Owner: enable \"Google Drive API\" in Google Cloud Console, then Sync now.";
        public const string ScopeMissing = "Google did not grant Drive access. Sign in again and tick the box that lets OrionX see, create and delete its own configuration data in your Google Drive.";
        public const string Expired = "Google sign-in expired. Sign in again.";
        public const string NotTester = "Google blocked sign-in: this Google account is not allowed to use OrionX yet. Owner: add it under Google Auth Platform > Audience > Test users (or publish the app).";
        public const string BadClient = "This OrionX build's Google sign-in is misconfigured (OAuth client rejected).";
        public const string Busy = "Google Drive is busy. Sync will retry shortly.";
        public const string Quota = "Your Google Drive storage is full.";

        [GeneratedRegex("[^A-Za-z0-9_,.-]")]
        private static partial Regex Unsafe();

        public static string Drive(int code, string body)
        {
            string reason = "", status = "", msg = "";
            try
            {
                if (JsonNode.Parse(body) is JsonObject root && root["error"] is JsonObject e)
                {
                    status = (string?)e["status"] ?? "";
                    msg = (string?)e["message"] ?? "";
                    if (e["errors"] is JsonArray errs && errs.Count > 0 && errs[0] is JsonObject e0)
                        reason = (string?)e0["reason"] ?? "";
                    if (e["details"] is JsonArray det)
                        foreach (JsonNode? d in det)
                            if (d is JsonObject dob && (string?)dob["reason"] is { Length: > 0 } r)
                                reason = reason.Length == 0 ? r : reason + "," + r;
                }
            }
            catch (System.Exception) { /* non-JSON body */ }
            string all = (reason + " " + status + " " + msg).ToLowerInvariant();
            if (all.Contains("accessnotconfigured") || all.Contains("service_disabled") || all.Contains("has not been used in project") || all.Contains("it is disabled")) return DriveApiOff;
            if (all.Contains("insufficientpermissions") || all.Contains("access_token_scope_insufficient") || all.Contains("insufficient authentication scopes")) return ScopeMissing;
            if (code == 401) return Expired;
            if (all.Contains("storagequotaexceeded")) return Quota;
            if (code == 429 || all.Contains("ratelimitexceeded") || code >= 500) return Busy;
            string tag = reason.Length > 0 ? reason : (status.Length > 0 ? status : "no detail");
            return $"Google Drive error {code} ({Unsafe().Replace(tag, "")})";
        }

        /// <summary>OAuth token endpoint error code (RFC 6749 "error" field).</summary>
        public static string Token(string error) => error switch
        {
            "invalid_grant" => Expired,
            "invalid_client" => BadClient + " Google said invalid_client: the desktop client secret in this build does not match client 482164824267-iojd….",
            "unauthorized_client" => BadClient + " Google said unauthorized_client: this client type may not use this sign-in flow.",
            "access_denied" or "org_internal" => NotTester,
            _ => "Google sign-in failed (" + Unsafe().Replace(error, "") + ")",
        };

        public static bool HasDriveScope(string? grantedScopes) =>
            grantedScopes == null || grantedScopes.Split(' ').Any(s => s.EndsWith("/auth/drive.appdata", System.StringComparison.Ordinal));
    }
}
