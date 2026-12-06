// Orion Connect on Windows: same Drive format as Android (SYNC-FORMAT.md).
// Categories here: tabs (hand-off), bookmarks, reading list, history.
// Not yet on Windows: settings, cookies, AI conversation, downloads, scroll/form state.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Security.Credentials;

namespace Orion.Sync
{
    internal static class OrionConnect
    {
        public static readonly string[] Categories = ["tabs", "bookmarks", "readinglist", "history"];
        public static readonly Dictionary<string, string> CategoryNames = new()
        {
            ["tabs"] = "Open tabs (continue on another device)",
            ["bookmarks"] = "Bookmarks",
            ["readinglist"] = "Reading list",
            ["history"] = "History (recent)",
        };

        private const string Vault = "OrionX Sync";
        private static readonly string Dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "OrionX", "sync");

        private static long Profile => App.StartupProfileId;
        private static string SettingsPath => Path.Combine(Dir, $"settings-{Profile}.json");
        private static string StatePath(string cat) => Path.Combine(Dir, $"state-{Profile}-{cat}.json");
        private static string KeyName => $"data-key-{Profile}";

        private static JsonObject? _settings;
        private static bool _running;
        private static DispatcherTimer? _timer;

        public static string Status { get; private set; } = "Off";
        public static List<JsonObject> OtherSessions { get; private set; } = [];
        public static event Action? StatusChanged;

        private static JsonObject Settings
        {
            get
            {
                if (_settings != null) return _settings;
                try { _settings = JsonNode.Parse(File.ReadAllText(SettingsPath)) as JsonObject; } catch (Exception) { }
                return _settings ??= new JsonObject();
            }
        }

        private static void SaveSettings()
        {
            try
            {
                Directory.CreateDirectory(Dir);
                File.WriteAllText(SettingsPath + ".tmp", Settings.ToJsonString());
                File.Move(SettingsPath + ".tmp", SettingsPath, true);
            }
            catch (Exception) { /* best effort */ }
        }

        private static string Get(string k, string def = "") => Settings[k] is JsonValue v && v.TryGetValue(out string? s) ? s : def;
        private static long GetLong(string k) => Settings[k] is JsonValue v && v.TryGetValue(out long l) ? l : 0;
        private static void Set(string k, JsonNode? v) { Settings[k] = v; SaveSettings(); }

        public static bool Configured => GoogleAuth.Configured;
        public static bool SignedIn => GoogleAuth.SignedIn;
        public static bool Enabled => Settings["on"] is JsonValue v && v.TryGetValue(out bool b) && b && DataKey() != null;
        public static bool Category(string c) => Settings["cat_" + c] is JsonValue v && v.TryGetValue(out bool b) && b;
        public static void SetCategory(string c, bool on) => Set("cat_" + c, on);

        public static string DeviceId
        {
            get
            {
                string id = Get("device");
                if (!SyncEngine.DeviceIdRegex().IsMatch(id))
                {
                    id = "w" + Guid.NewGuid().ToString("N")[..15];
                    Set("device", id);
                }
                return id;
            }
        }

        public static string DeviceName
        {
            get { string n = Get("name"); return n.Length > 0 ? n : Environment.MachineName + " (Windows)"; }
            set => Set("name", value.Trim());
        }

        private static byte[]? DataKey()
        {
            try
            {
                var c = new PasswordVault().Retrieve(Vault, KeyName);
                c.RetrievePassword();
                byte[] k = Convert.FromBase64String(c.Password ?? "");
                return k.Length == 32 ? k : null;
            }
            catch (Exception) { return null; }
        }

        private static void SaveDataKey(byte[]? key)
        {
            try { var v = new PasswordVault(); v.Remove(v.Retrieve(Vault, KeyName)); } catch (Exception) { }
            if (key != null)
                try { new PasswordVault().Add(new PasswordCredential(Vault, KeyName, Convert.ToBase64String(key))); } catch (Exception) { }
        }

        private static void SetStatus(string s)
        {
            Status = s;
            StatusChanged?.Invoke();
        }

        /// <summary>Called once per process after the first window is up.</summary>
        public static void Start()
        {
            if (_timer != null) return;
            _timer = new DispatcherTimer { Interval = TimeSpan.FromMinutes(5) };
            _timer.Tick += (_, _) => _ = SyncNowAsync();
            _timer.Start();
            if (Enabled) _ = SyncNowAsync();
        }

        public static async Task SignInAsync() => await GoogleAuth.SignInAsync(default);

        public static async Task UnlockAsync(string passphrase)
        {
            byte[] key = await Task.Run(() => KeyBootstrap.EnsureKeyAsync(new GoogleDriveStore(), passphrase));
            SaveDataKey(key);
            Set("on", true);
        }

        public static void TurnOff(bool signOutGoogle)
        {
            Set("on", false);
            SaveDataKey(null);
            foreach (string c in Categories) try { File.Delete(StatePath(c)); } catch (Exception) { }
            if (signOutGoogle) GoogleAuth.SignOut();
            OtherSessions = [];
            SetStatus("Off");
        }

        public static async Task ForgetThisDeviceAsync()
        {
            try { await new SyncEngine(new GoogleDriveStore(), DeviceId).DeleteOwnFilesAsync(); }
            finally { TurnOff(false); }
        }

        // ---------- local data (UI thread) ----------
        private static bool Syncable(string url) =>
            url.StartsWith("https://", StringComparison.OrdinalIgnoreCase) || url.StartsWith("http://", StringComparison.OrdinalIgnoreCase);

        private static Dictionary<string, string> UrlMap(IEnumerable<string> urls)
        {
            var m = new Dictionary<string, string>();
            foreach (string u in urls)
                if (Syncable(u)) m[SyncCrypto.Hash(u)] = u;
            return m;
        }

        private static Dictionary<string, string> LocalFor(string cat) => cat switch
        {
            "bookmarks" => UrlMap(OrionBackend.GetBookmarks(Profile).Select(b => b.Url)),
            "readinglist" => UrlMap(OrionBackend.GetReadingList(Profile).Select(r => r.Address)),
            "history" => UrlMap(OrionBackend.GetRecentHistory(Profile).Select(h => h.Address).Take(300)),
            _ => [],
        };

        private static string HostTitle(string url) => Uri.TryCreate(url, UriKind.Absolute, out Uri? u) ? u.Host : url;

        private static bool ApplyFor(string cat, Dictionary<string, string> result)
        {
            bool changed = false;
            switch (cat)
            {
                case "bookmarks":
                {
                    var local = OrionBackend.GetBookmarks(Profile).Where(b => Syncable(b.Url)).ToList();
                    var have = new HashSet<string>(local.Select(b => SyncCrypto.Hash(b.Url)));
                    foreach (var b in local)
                        if (!result.ContainsKey(SyncCrypto.Hash(b.Url))) { OrionBackend.DeleteBookmark(b.Id); changed = true; }
                    foreach (var e in result)
                        if (!have.Contains(e.Key)) { OrionBackend.CreateBookmark(Profile, HostTitle(e.Value), e.Value); changed = true; }
                    if (changed) BookmarksChanged.Notify();
                    break;
                }
                case "readinglist":
                {
                    var local = OrionBackend.GetReadingList(Profile).Where(r => Syncable(r.Address)).ToList();
                    var have = new HashSet<string>(local.Select(r => SyncCrypto.Hash(r.Address)));
                    long[] gone = local.Where(r => !result.ContainsKey(SyncCrypto.Hash(r.Address))).Select(r => r.Id.Value).ToArray();
                    if (gone.Length > 0) { OrionBackend.DeleteReadingListEntries(gone); changed = true; }
                    foreach (var e in result)
                        if (!have.Contains(e.Key)) { OrionBackend.AddReadingListEntry(Profile, HostTitle(e.Value), e.Value); changed = true; }
                    if (changed) ReadingListChanged.Notify();
                    break;
                }
                case "history":
                {
                    // History is additive on desktop: other devices' visits are added, nothing is deleted.
                    var have = new HashSet<string>(OrionBackend.GetRecentHistory(Profile).Select(h => SyncCrypto.Hash(h.Address)));
                    foreach (var e in result)
                        if (!have.Contains(e.Key)) { OrionBackend.AddHistoryEntry(Profile, e.Value, HostTitle(e.Value)); changed = true; }
                    break;
                }
            }
            return changed;
        }

        private static JsonObject CaptureSession()
        {
            var tabs = new JsonArray();
            foreach (MainWindow w in MainWindow.AllWindows)
            {
                var vm = w.MainWindowContent.ViewModel;
                BrowserTab? active = vm.ActiveTab;
                foreach (TabGroupViewModel g in vm.TabGroups)
                    foreach (BrowserTab t in g.Model.FlattenedTabs)
                    {
                        if (!Syncable(t.Url) || tabs.Count >= 100) continue;
                        tabs.Add(new JsonObject { ["url"] = t.Url, ["title"] = t.Title, ["active"] = ReferenceEquals(t, active) });
                    }
            }
            return new JsonObject { ["tabs"] = tabs };
        }

        // ---------- sync pass ----------
        public static async Task SyncNowAsync()
        {
            if (_running || !Enabled) return;
            byte[]? key = DataKey();
            if (key == null) return;
            _running = true;
            SetStatus("Syncing…");
            try
            {
                var store = new GoogleDriveStore();
                var engine = new SyncEngine(store, DeviceId);
                foreach (string cat in new[] { "bookmarks", "readinglist", "history" })
                    if (Category(cat))
                        await SyncMapAsync(engine, key, cat, cat != "history", cat == "history" ? 300 : int.MaxValue);
                if (Category("tabs"))
                    await SyncTabsAsync(engine, key);
                SetStatus("Synced " + DateTime.Now.ToString("HH:mm"));
            }
            catch (SignInRequiredException e) { SetStatus(e.Message); }
            catch (WrongPassphraseException) { SetStatus("Wrong sync passphrase"); }
            catch (Exception e) { SetStatus("Sync failed: " + (e.Message.Length > 140 ? e.Message[..140] : e.Message)); }
            finally { _running = false; }
        }

        private static async Task SyncMapAsync(SyncEngine engine, byte[] key, string cat, bool tombstones, int maxOwn)
        {
            string dev = DeviceId;
            var own = new Dictionary<string, SyncRec>();
            var known = new Dictionary<string, string>();
            bool hadState = File.Exists(StatePath(cat));
            if (hadState)
            {
                try
                {
                    var o = JsonNode.Parse(File.ReadAllText(StatePath(cat))) as JsonObject;
                    if (o?["own"] is JsonObject ow)
                        foreach (var kv in ow)
                            if (kv.Value is JsonObject r)
                                own[kv.Key] = new SyncRec(kv.Key, (long?)r["l"] ?? 0, (bool?)r["d"] ?? false, dev, (string?)r["p"] ?? "");
                    if (o?["known"] is JsonObject kn)
                        foreach (var kv in kn) known[kv.Key] = (string?)kv.Value ?? "";
                }
                catch (Exception) { own.Clear(); known.Clear(); }
            }
            if (own.Count == 0)
            {
                foreach (SyncRec r in (await engine.OwnAsync(cat)).Values)
                {
                    if (r.Deleted) { own[r.Id] = r; continue; }
                    try { own[r.Id] = r with { Payload = SyncCrypto.OpenString(key, $"{cat}|{r.Id}", r.Payload) }; } catch (Exception) { }
                }
            }
            var merged = new Dictionary<string, SyncRec>();
            foreach (SyncRec r in (await engine.PullAsync(cat)).Values)
            {
                if (r.Device == dev) continue;
                if (r.Deleted) { merged[r.Id] = r; continue; }
                try { merged[r.Id] = r with { Payload = SyncCrypto.OpenString(key, $"{cat}|{r.Id}", r.Payload) }; } catch (Exception) { }
            }
            Dictionary<string, string> local = LocalFor(cat);
            if (!hadState || known.Count == 0)
                foreach (var e in local)
                    if (merged.ContainsKey(e.Key) || own.ContainsKey(e.Key)) known[e.Key] = e.Value;

            var res = SyncData.Merge(dev, own, local, known, merged, tombstones, maxOwn);
            if (!Enabled) return;
            if (res.OwnChanged || !hadState)
                await engine.PushAsync(cat, res.Own.Values.Select(r => r.Deleted ? r
                    : r with { Payload = SyncCrypto.Seal(key, $"{cat}|{r.Id}", Encoding.UTF8.GetBytes(r.Payload)) }));

            var ownJ = new JsonObject();
            foreach (SyncRec r in res.Own.Values)
            {
                var o = new JsonObject { ["l"] = r.Lamport };
                if (r.Deleted) o["d"] = true; else o["p"] = r.Payload;
                ownJ[r.Id] = o;
            }
            var knJ = new JsonObject();
            foreach (var e in res.Known) knJ[e.Key] = e.Value;
            Directory.CreateDirectory(Dir);
            File.WriteAllText(StatePath(cat) + ".tmp", new JsonObject { ["own"] = ownJ, ["known"] = knJ }.ToJsonString());
            File.Move(StatePath(cat) + ".tmp", StatePath(cat), true);

            bool differs = res.Local.Count != local.Count || res.Local.Any(e => !local.ContainsKey(e.Key));
            if (differs && Enabled) ApplyFor(cat, res.Local);
        }

        private static async Task SyncTabsAsync(SyncEngine engine, byte[] key)
        {
            JsonObject session = CaptureSession();
            string sig = session.ToJsonString();
            if (sig != Get("tabs_sig"))
            {
                long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
                session["device"] = DeviceId;
                session["name"] = DeviceName;
                session["time"] = now;
                long lam = GetLong("tabs_l") + 1;
                await engine.PushAsync("tabs", [new SyncRec("session", lam, false, DeviceId,
                    SyncCrypto.Seal(key, "tabs|session", Encoding.UTF8.GetBytes(session.ToJsonString())))]);
                Settings["tabs_l"] = lam;
                Settings["tabs_sig"] = sig;
                Settings["local_active"] = now;
                SaveSettings();
            }
            var others = new List<JsonObject>();
            foreach (var kv in await engine.OthersSingleAsync("tabs", "session", key))
            {
                try
                {
                    if (JsonNode.Parse(kv.Value) is JsonObject s && (string?)s["device"] == kv.Key) others.Add(s);
                }
                catch (Exception) { }
            }
            OtherSessions = others.OrderByDescending(s => (long?)s["time"] ?? 0).ToList();
            JsonObject? newest = OtherSessions.FirstOrDefault();
            if (newest == null) return;
            string dev = (string?)newest["device"] ?? "";
            long t = (long?)newest["time"] ?? 0;
            long nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            if (t > GetLong("seen_" + dev) && t > GetLong("local_active") && nowMs - t < 24L * 3600 * 1000
                && newest["tabs"] is JsonArray a && a.Count > 0)
            {
                Set("seen_" + dev, t);
                _ = OfferHandoffAsync(newest);
            }
        }

        // ---------- hand-off UI ----------
        public static async Task OfferHandoffAsync(JsonObject session, bool askFirst = true)
        {
            MainWindow? w = MainWindow.MostRecent ?? MainWindow.AllWindows.FirstOrDefault();
            if (w?.Content?.XamlRoot is not XamlRoot root || session["tabs"] is not JsonArray tabs) return;
            var list = new StackPanel { Spacing = 4 };
            var boxes = new List<(CheckBox box, string url, bool active)>();
            foreach (JsonNode? n in tabs)
            {
                if (n is not JsonObject t) continue;
                string url = (string?)t["url"] ?? "";
                if (!Syncable(url)) continue;
                bool active = (bool?)t["active"] ?? false;
                string title = (string?)t["title"] ?? "";
                var cb = new CheckBox
                {
                    IsChecked = true,
                    Content = (active ? "● " : "") + (title.Length > 0 ? title : url) + "\n" + url,
                };
                ToolTipService.SetToolTip(cb, url);
                boxes.Add((cb, url, active));
                list.Children.Add(cb);
            }
            if (boxes.Count == 0) return;
            var dlg = new ContentDialog
            {
                XamlRoot = root,
                Title = askFirst ? $"Continue from {(string?)session["name"] ?? "your other device"}?" : $"Tabs on {(string?)session["name"] ?? "other device"}",
                Content = new ScrollViewer { Content = list, MaxHeight = 420 },
                PrimaryButtonText = "Open selected",
                CloseButtonText = askFirst ? "Dismiss" : "Close",
                DefaultButton = ContentDialogButton.Primary,
            };
            if (await dlg.ShowAsync() != ContentDialogResult.Primary) return;
            var chosen = boxes.Where(b => b.box.IsChecked == true).ToList();
            foreach (var b in chosen.OrderBy(b => b.active))
                w.MainWindowContent.OpenLink(b.url, b.active ? OrionBackend.OpenDisposition.NewForegroundTab : OrionBackend.OpenDisposition.NewBackgroundTab);
        }
    }
}
