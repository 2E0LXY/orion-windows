// Google sign-in (installed-app loopback flow with PKCE, system browser) and a
// Drive v3 appDataFolder store. Tokens live in the Windows Credential Locker.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using System.Threading;
using System.Threading.Tasks;
using Windows.Security.Credentials;

namespace Orion.Sync
{
    internal sealed class SignInRequiredException : IOException
    {
        public SignInRequiredException(string msg) : base(msg) { }
    }

    internal static class GoogleAuth
    {
        public const string Scope = "https://www.googleapis.com/auth/drive.appdata";
        private const string ClientId = "482164824267-iojd2223m076cnud7e7eln4cmhtrmdbq.apps.googleusercontent.com";
        private const string Vault = "OrionX Sync";
        private const string RefreshName = "google-refresh";

        internal static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(45) };

        private static string? _access;
        private static DateTime _accessUntil;

        /// <summary>Desktop OAuth client secret, injected at build time from the
        /// ORION_GOOGLE_DESKTOP_CLIENT_SECRET Actions secret. Empty in local builds.</summary>
        private static string ClientSecret =>
            typeof(GoogleAuth).Assembly.GetCustomAttributes<AssemblyMetadataAttribute>()
                .FirstOrDefault(a => a.Key == "OrionGoogleClientSecret")?.Value?.Trim().Trim('"', '\'').Trim() ?? "";

        public static bool Configured => ClientSecret.Length > 0;

        public static bool SignedIn => LoadRefresh().Length > 0;

        private static string LoadRefresh()
        {
            try
            {
                var c = new PasswordVault().Retrieve(Vault, RefreshName);
                c.RetrievePassword();
                return c.Password ?? "";
            }
            catch (Exception) { return ""; }
        }

        private static void SaveRefresh(string token)
        {
            ClearRefresh();
            try { new PasswordVault().Add(new PasswordCredential(Vault, RefreshName, token)); }
            catch (Exception) { /* locker unavailable */ }
        }

        private static void ClearRefresh()
        {
            try { var v = new PasswordVault(); v.Remove(v.Retrieve(Vault, RefreshName)); }
            catch (Exception) { /* nothing stored */ }
        }

        public static void SignOut()
        {
            string rt = LoadRefresh();
            ClearRefresh();
            _access = null;
            if (rt.Length > 0)
                _ = Http.PostAsync("https://oauth2.googleapis.com/revoke",
                    new FormUrlEncodedContent(new Dictionary<string, string> { ["token"] = rt }));
        }

        private static string B64Url(byte[] b) => Convert.ToBase64String(b).TrimEnd('=').Replace('+', '-').Replace('/', '_');

        /// <summary>Opens Google's consent page in the default browser and waits for the loopback redirect.</summary>
        public static async Task SignInAsync(CancellationToken ct)
        {
            if (!Configured)
                throw new IOException("This build has no Google sign-in configured");
            var listener = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0);
            listener.Start();
            try
            {
                await SignInWithListenerAsync(listener, ct);
            }
            finally
            {
                listener.Stop();
            }
        }

        private static async Task SignInWithListenerAsync(System.Net.Sockets.TcpListener listener, CancellationToken ct)
        {
            int port = ((IPEndPoint)listener.LocalEndpoint).Port;
            string redirect = $"http://127.0.0.1:{port}/";
            string verifier = B64Url(RandomNumberGenerator.GetBytes(32));
            string challenge = B64Url(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)));
            string state = B64Url(RandomNumberGenerator.GetBytes(16));
            string url = "https://accounts.google.com/o/oauth2/v2/auth?response_type=code"
                + "&client_id=" + Uri.EscapeDataString(ClientId)
                + "&redirect_uri=" + Uri.EscapeDataString(redirect)
                + "&scope=" + Uri.EscapeDataString(Scope)
                + "&code_challenge=" + challenge + "&code_challenge_method=S256"
                + "&state=" + state + "&access_type=offline&prompt=consent";
            System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true });

            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            timeout.CancelAfter(TimeSpan.FromMinutes(5));
            string? code = null, error = null;
            while (code == null && error == null)
            {
                using var client = await listener.AcceptTcpClientAsync(timeout.Token);
                using var stream = client.GetStream();
                var buf = new byte[8192];
                int n = await stream.ReadAsync(buf, timeout.Token);
                string req = Encoding.ASCII.GetString(buf, 0, n);
                string line = req.Split("\r\n")[0];
                string[] parts = line.Split(' ');
                if (parts.Length < 2 || !parts[1].StartsWith("/?", StringComparison.Ordinal))
                {
                    await Respond(stream, 404, "Not found", timeout.Token);
                    continue;
                }
                var q = System.Web.HttpUtility.ParseQueryString(parts[1][2..]);
                if (q["state"] != state)
                {
                    await Respond(stream, 400, "Sign-in failed: state mismatch. Close this tab and try again.", timeout.Token);
                    error = "state mismatch";
                    break;
                }
                code = q["code"];
                error = code == null ? (q["error"] ?? "no code") : null;
                await Respond(stream, 200, code != null
                    ? "OrionX is signed in to Google Drive sync. You can close this tab."
                    : "Sign-in was cancelled. You can close this tab.", timeout.Token);
            }
            if (code == null)
                throw new IOException(error == "access_denied" ? "Sign-in cancelled (or this Google account is not a test user of OrionX)" : SyncErrors.Token(error ?? "unknown"));

            JsonObject tok = await TokenRequest(new Dictionary<string, string>
            {
                ["code"] = code,
                ["client_id"] = ClientId,
                ["client_secret"] = ClientSecret,
                ["redirect_uri"] = redirect,
                ["grant_type"] = "authorization_code",
                ["code_verifier"] = verifier,
            });
            if (!SyncErrors.HasDriveScope((string?)tok["scope"]))
                throw new IOException(SyncErrors.ScopeMissing);
            string refresh = (string?)tok["refresh_token"] ?? "";
            if (refresh.Length == 0) throw new IOException("Google did not return a refresh token");
            SaveRefresh(refresh);
            Remember(tok);
        }

        private static async Task Respond(Stream s, int status, string text, CancellationToken ct)
        {
            string body = "<!doctype html><meta charset=utf-8><title>OrionX</title><body style=\"font-family:Segoe UI,sans-serif;background:#02020a;color:#eef;padding:48px\"><h2>"
                + WebUtility.HtmlEncode(text) + "</h2></body>";
            byte[] b = Encoding.UTF8.GetBytes(body);
            string head = $"HTTP/1.1 {status} OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {b.Length}\r\nConnection: close\r\n\r\n";
            await s.WriteAsync(Encoding.ASCII.GetBytes(head), ct);
            await s.WriteAsync(b, ct);
        }

        private static void Remember(JsonObject tok)
        {
            _access = (string?)tok["access_token"];
            int secs = (int?)tok["expires_in"] ?? 3000;
            _accessUntil = DateTime.UtcNow.AddSeconds(Math.Max(60, secs - 120));
        }

        private static async Task<JsonObject> TokenRequest(Dictionary<string, string> form)
        {
            using HttpResponseMessage r = await Http.PostAsync("https://oauth2.googleapis.com/token", new FormUrlEncodedContent(form));
            string body = await r.Content.ReadAsStringAsync();
            JsonObject? o = null;
            try { o = JsonNode.Parse(body) as JsonObject; } catch (Exception) { }
            if (!r.IsSuccessStatusCode || o == null)
            {
                string err = (string?)o?["error"] ?? ("http_" + (int)r.StatusCode);
                if (err == "invalid_grant")
                {
                    ClearRefresh();
                    throw new SignInRequiredException(SyncErrors.Expired);
                }
                throw new IOException(SyncErrors.Token(err));
            }
            return o;
        }

        public static void Invalidate() => _access = null;

        public static async Task<string> AccessTokenAsync()
        {
            if (_access != null && DateTime.UtcNow < _accessUntil) return _access;
            string rt = LoadRefresh();
            if (rt.Length == 0) throw new SignInRequiredException("Sign in with Google first.");
            Remember(await TokenRequest(new Dictionary<string, string>
            {
                ["refresh_token"] = rt,
                ["client_id"] = ClientId,
                ["client_secret"] = ClientSecret,
                ["grant_type"] = "refresh_token",
            }));
            return _access ?? throw new IOException("No access token");
        }
    }

    internal sealed class GoogleDriveStore : IDriveStore
    {
        private const string Api = "https://www.googleapis.com/drive/v3/files";
        private const string Upload = "https://www.googleapis.com/upload/drive/v3/files";

        private static async Task<HttpResponseMessage> Send(Func<HttpRequestMessage> make)
        {
            for (int attempt = 0; ; attempt++)
            {
                using HttpRequestMessage req = make();
                req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", await GoogleAuth.AccessTokenAsync());
                HttpResponseMessage r = await GoogleAuth.Http.SendAsync(req);
                if (r.StatusCode == HttpStatusCode.Unauthorized && attempt == 0)
                {
                    r.Dispose();
                    GoogleAuth.Invalidate();
                    continue;
                }
                if (!r.IsSuccessStatusCode && r.StatusCode != HttpStatusCode.NotFound)
                {
                    string msg = await r.Content.ReadAsStringAsync();
                    int code = (int)r.StatusCode;
                    r.Dispose();
                    string text = SyncErrors.Drive(code, msg);
                    if (code == 401) throw new SignInRequiredException(text);
                    throw new IOException(text);
                }
                return r;
            }
        }

        public async Task<List<DriveFile>> ListAsync()
        {
            var outp = new List<DriveFile>();
            string? page = null;
            do
            {
                string url = Api + "?spaces=appDataFolder&pageSize=1000&fields=" + Uri.EscapeDataString("nextPageToken,files(id,name,createdTime)")
                    + (page == null ? "" : "&pageToken=" + Uri.EscapeDataString(page));
                using HttpResponseMessage r = await Send(() => new HttpRequestMessage(HttpMethod.Get, url));
                var o = JsonNode.Parse(await r.Content.ReadAsStringAsync()) as JsonObject ?? throw new IOException("Bad Drive list");
                if (o["files"] is JsonArray files)
                    foreach (JsonNode? f in files)
                    {
                        if (f is not JsonObject fo) continue;
                        long created = DateTimeOffset.TryParse((string?)fo["createdTime"], out var dt) ? dt.ToUnixTimeMilliseconds() : 0;
                        outp.Add(new DriveFile((string?)fo["id"] ?? "", (string?)fo["name"] ?? "", created));
                    }
                page = (string?)o["nextPageToken"];
                if (string.IsNullOrEmpty(page)) page = null;
            } while (page != null && outp.Count < 10000);
            return outp;
        }

        public async Task<byte[]> ReadAsync(string id)
        {
            using HttpResponseMessage r = await Send(() => new HttpRequestMessage(HttpMethod.Get, $"{Api}/{Uri.EscapeDataString(id)}?alt=media"));
            if (r.StatusCode == HttpStatusCode.NotFound) return [];
            if (r.Content.Headers.ContentLength > SyncEngine.MaxFile + 1) return [];
            return await r.Content.ReadAsByteArrayAsync();
        }

        public async Task<string> WriteAsync(string name, byte[] data, string? existingId)
        {
            HttpResponseMessage r;
            if (existingId != null)
            {
                r = await Send(() => new HttpRequestMessage(HttpMethod.Patch, $"{Upload}/{Uri.EscapeDataString(existingId)}?uploadType=media&fields=id")
                {
                    Content = new ByteArrayContent(data) { Headers = { ContentType = new MediaTypeHeaderValue("application/json") } },
                });
            }
            else
            {
                var meta = new JsonObject { ["name"] = name, ["parents"] = new JsonArray("appDataFolder") };
                r = await Send(() =>
                {
                    var multi = new MultipartContent("related");
                    multi.Add(new StringContent(meta.ToJsonString(), Encoding.UTF8, "application/json"));
                    multi.Add(new ByteArrayContent(data) { Headers = { ContentType = new MediaTypeHeaderValue("application/json") } });
                    return new HttpRequestMessage(HttpMethod.Post, Upload + "?uploadType=multipart&fields=id") { Content = multi };
                });
            }
            using (r)
            {
                if (r.StatusCode == HttpStatusCode.NotFound) throw new IOException("Drive file disappeared");
                var o = JsonNode.Parse(await r.Content.ReadAsStringAsync()) as JsonObject;
                return (string?)o?["id"] ?? throw new IOException("Drive returned no file id");
            }
        }

        public async Task DeleteAsync(string id)
        {
            using HttpResponseMessage r = await Send(() => new HttpRequestMessage(HttpMethod.Delete, $"{Api}/{Uri.EscapeDataString(id)}"));
        }
    }
}
