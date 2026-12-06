// OrionX sync (Orion Connect) core, wire-compatible with the Android reference
// implementation and shared/orion-connect/SYNC-FORMAT.md: per-device files in the
// user's Google Drive appDataFolder, AES-256-GCM sealed records, Lamport clocks.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace Orion.Sync
{
    internal static class SyncCrypto
    {
        public static byte[] NewKey() => RandomNumberGenerator.GetBytes(32);

        public static string Seal(byte[] key, string aad, byte[] plain)
        {
            byte[] nonce = RandomNumberGenerator.GetBytes(12);
            byte[] ct = new byte[plain.Length];
            byte[] tag = new byte[16];
            using (var gcm = new AesGcm(key, 16))
                gcm.Encrypt(nonce, plain, ct, tag, Encoding.UTF8.GetBytes(aad));
            byte[] all = new byte[12 + ct.Length + 16];
            nonce.CopyTo(all, 0);
            ct.CopyTo(all, 12);
            tag.CopyTo(all, 12 + ct.Length);
            return Convert.ToBase64String(all).TrimEnd('=');
        }

        public static byte[] Open(byte[] key, string aad, string sealedB64)
        {
            string s = sealedB64.Trim();
            s = s.PadRight(s.Length + (4 - s.Length % 4) % 4, '=');
            byte[] all = Convert.FromBase64String(s);
            if (all.Length < 12 + 16)
                throw new CryptographicException("sealed payload too short");
            int n = all.Length - 28;
            byte[] plain = new byte[n];
            using (var gcm = new AesGcm(key, 16))
                gcm.Decrypt(all.AsSpan(0, 12), all.AsSpan(12, n), all.AsSpan(12 + n, 16), plain, Encoding.UTF8.GetBytes(aad));
            return plain;
        }

        public static string OpenString(byte[] key, string aad, string sealedB64) =>
            Encoding.UTF8.GetString(Open(key, aad, sealedB64));

        /// <summary>First 24 hex characters of SHA-256 (record ids for URLs and hosts).</summary>
        public static string Hash(string s)
        {
            byte[] d = SHA256.HashData(Encoding.UTF8.GetBytes(s));
            return Convert.ToHexString(d, 0, 12).ToLowerInvariant();
        }
    }

    internal sealed record DriveFile(string Id, string Name, long Created);

    internal interface IDriveStore
    {
        Task<List<DriveFile>> ListAsync();
        Task<byte[]> ReadAsync(string id);
        Task<string> WriteAsync(string name, byte[] data, string? existingId);
        Task DeleteAsync(string id);
    }

    internal sealed class WrongPassphraseException : IOException
    {
        public WrongPassphraseException() : base("Wrong sync passphrase") { }
    }

    internal static class KeyBootstrap
    {
        private const string Name = "orion-key.json";
        public const int Iterations = 310000;

        private static async Task<DriveFile?> OldestAsync(IDriveStore s)
        {
            DriveFile? best = null;
            foreach (DriveFile f in await s.ListAsync())
            {
                if (f.Name != Name) continue;
                if (best == null || f.Created < best.Created || (f.Created == best.Created && string.CompareOrdinal(f.Id, best.Id) < 0))
                    best = f;
            }
            return best;
        }

        private static byte[] Kek(string passphrase, byte[] salt, int iter) =>
            Rfc2898DeriveBytes.Pbkdf2(Encoding.UTF8.GetBytes(passphrase), salt, iter, HashAlgorithmName.SHA256, 32);

        private static byte[] Wrap(byte[] key, byte[] salt, int iter, string passphrase)
        {
            var o = new JsonObject
            {
                ["v"] = 2,
                ["iter"] = iter,
                ["salt"] = Convert.ToBase64String(salt),
                ["wrapped"] = SyncCrypto.Seal(Kek(passphrase, salt, iter), "orion-key", key),
            };
            return Encoding.UTF8.GetBytes(o.ToJsonString());
        }

        /// <summary>Unlocks (or creates) the account data key. Concurrent first runs converge on the oldest key file.</summary>
        public static async Task<byte[]> EnsureKeyAsync(IDriveStore s, string passphrase)
        {
            if (passphrase.Length < 8)
                throw new IOException("Sync passphrase must be at least 8 characters");
            DriveFile? found = await OldestAsync(s);
            if (found == null)
            {
                byte[] key = SyncCrypto.NewKey(), salt = SyncCrypto.NewKey();
                string mine = await s.WriteAsync(Name, Wrap(key, salt, Iterations, passphrase), null);
                found = await OldestAsync(s) ?? throw new IOException("key file vanished");
                if (found.Id == mine) return key;
                await s.DeleteAsync(mine); // another device won the race
            }
            JsonObject o;
            try { o = JsonNode.Parse(await s.ReadAsync(found.Id)) as JsonObject ?? throw new IOException("invalid key file"); }
            catch (System.Text.Json.JsonException) { throw new IOException("invalid key file"); }
            int v = (int?)o["v"] ?? 0;
            if (v == 1)
            {
                byte[] key = Convert.FromBase64String((string?)o["key"] ?? "");
                if (key.Length != 32) throw new IOException("invalid key file");
                await s.WriteAsync(Name, Wrap(key, SyncCrypto.NewKey(), Iterations, passphrase), found.Id);
                return key;
            }
            if (v != 2) throw new IOException("unsupported key file");
            int iter = (int?)o["iter"] ?? 0;
            if (iter < 100000 || iter > 5000000) throw new IOException("invalid key file");
            byte[] saltB = Convert.FromBase64String((string?)o["salt"] ?? "");
            try
            {
                byte[] key = SyncCrypto.Open(Kek(passphrase, saltB, iter), "orion-key", (string?)o["wrapped"] ?? "");
                if (key.Length != 32) throw new IOException("invalid key file");
                return key;
            }
            catch (CryptographicException) { throw new WrongPassphraseException(); }
        }
    }

    internal sealed record SyncRec(string Id, long Lamport, bool Deleted, string Device, string Payload)
    {
        public bool NewerThan(SyncRec o) => Lamport > o.Lamport || (Lamport == o.Lamport && string.CompareOrdinal(Device, o.Device) > 0);
    }

    internal sealed partial class SyncEngine
    {
        public const int MaxFile = 2 * 1024 * 1024;
        private static readonly HashSet<string> Categories = ["bookmarks", "settings", "readinglist", "tabs", "history", "cookies", "passwords", "ai", "downloads"];

        [GeneratedRegex("^[A-Za-z0-9_-]{4,64}$")]
        internal static partial Regex DeviceIdRegex();

        private readonly IDriveStore _store;
        private readonly string _device;

        public SyncEngine(IDriveStore store, string deviceId)
        {
            if (!DeviceIdRegex().IsMatch(deviceId)) throw new ArgumentException("bad device id");
            _store = store;
            _device = deviceId;
        }

        public static string FileName(string category, string device) => $"orion-{category}-{device}.json";

        private static void Check(string c)
        {
            if (!Categories.Contains(c)) throw new ArgumentException("unknown category");
        }

        private static Dictionary<string, SyncRec> Parse(byte[] data, string category, string owner, bool checkHeader)
        {
            var outp = new Dictionary<string, SyncRec>();
            if (data.Length > MaxFile) return outp;
            try
            {
                if (JsonNode.Parse(data) is not JsonObject root) return outp;
                if (checkHeader && ((int?)root["v"] != 1 || (string?)root["category"] != category || (string?)root["device"] != owner))
                    return outp;
                if (root["records"] is not JsonObject recs) return outp;
                foreach (var kv in recs)
                {
                    if (kv.Value is not JsonObject r) continue;
                    outp[kv.Key] = new SyncRec(kv.Key, (long?)r["l"] ?? 0, (bool?)r["d"] ?? false, owner, (string?)r["p"] ?? "");
                }
            }
            catch (Exception) { /* one bad device file must not break sync */ }
            return outp;
        }

        /// <summary>Merged view across all devices (including this one).</summary>
        public async Task<Dictionary<string, SyncRec>> PullAsync(string category)
        {
            Check(category);
            string prefix = $"orion-{category}-";
            var merged = new Dictionary<string, SyncRec>();
            foreach (DriveFile f in await _store.ListAsync())
            {
                if (!f.Name.StartsWith(prefix, StringComparison.Ordinal) || !f.Name.EndsWith(".json", StringComparison.Ordinal)) continue;
                string owner = f.Name[prefix.Length..^5];
                if (!DeviceIdRegex().IsMatch(owner)) continue;
                foreach (SyncRec rec in Parse(await _store.ReadAsync(f.Id), category, owner, true).Values)
                    if (!merged.TryGetValue(rec.Id, out SyncRec? cur) || rec.NewerThan(cur))
                        merged[rec.Id] = rec;
            }
            return merged;
        }

        public async Task<Dictionary<string, SyncRec>> OwnAsync(string category)
        {
            Check(category);
            string name = FileName(category, _device);
            foreach (DriveFile f in await _store.ListAsync())
                if (f.Name == name)
                    return Parse(await _store.ReadAsync(f.Id), category, _device, false);
            return [];
        }

        /// <summary>Per-device single-record files (tabs session, AI conversation): device -> decrypted payload.</summary>
        public async Task<Dictionary<string, string>> OthersSingleAsync(string category, string recordId, byte[] key)
        {
            Check(category);
            string prefix = $"orion-{category}-";
            var outp = new Dictionary<string, string>();
            foreach (DriveFile f in await _store.ListAsync())
            {
                if (!f.Name.StartsWith(prefix, StringComparison.Ordinal) || !f.Name.EndsWith(".json", StringComparison.Ordinal)) continue;
                string owner = f.Name[prefix.Length..^5];
                if (owner == _device || !DeviceIdRegex().IsMatch(owner)) continue;
                var recs = Parse(await _store.ReadAsync(f.Id), category, owner, true);
                if (!recs.TryGetValue(recordId, out SyncRec? r) || r.Deleted) continue;
                try { outp[owner] = SyncCrypto.OpenString(key, $"{category}|{recordId}", r.Payload); }
                catch (Exception) { /* wrong key or tampered */ }
            }
            return outp;
        }

        public async Task PushAsync(string category, IEnumerable<SyncRec> own)
        {
            Check(category);
            var recs = new JsonObject();
            foreach (SyncRec r in own)
            {
                if (r.Device != _device) throw new ArgumentException("record not owned by this device");
                var o = new JsonObject { ["l"] = r.Lamport };
                if (r.Deleted) o["d"] = true; else o["p"] = r.Payload;
                recs[r.Id] = o;
            }
            var root = new JsonObject { ["v"] = 1, ["category"] = category, ["device"] = _device, ["records"] = recs };
            byte[] data = Encoding.UTF8.GetBytes(root.ToJsonString());
            if (data.Length > MaxFile) throw new IOException("category too large");
            string name = FileName(category, _device);
            string? existing = (await _store.ListAsync()).FirstOrDefault(f => f.Name == name)?.Id;
            await _store.WriteAsync(name, data, existing);
        }

        public async Task DeleteOwnFilesAsync()
        {
            string suffix = $"-{_device}.json";
            foreach (DriveFile f in await _store.ListAsync())
                if (f.Name.StartsWith("orion-", StringComparison.Ordinal) && f.Name.EndsWith(suffix, StringComparison.Ordinal))
                    await _store.DeleteAsync(f.Id);
        }
    }

    internal static class SyncData
    {
        internal sealed record Result(Dictionary<string, string> Local, Dictionary<string, SyncRec> Own, Dictionary<string, string> Known, bool OwnChanged);

        /// <summary>Same rules as Android SyncData.merge.</summary>
        public static Result Merge(string device, Dictionary<string, SyncRec> own, Dictionary<string, string> local,
            Dictionary<string, string> known, Dictionary<string, SyncRec> merged, bool tombstones, int maxOwn)
        {
            var mine = new Dictionary<string, SyncRec>(own);
            long clock = 0;
            foreach (SyncRec r in merged.Values) clock = Math.Max(clock, r.Lamport);
            foreach (SyncRec r in mine.Values) clock = Math.Max(clock, r.Lamport);
            long next = clock + 1;
            bool changed = false;
            foreach (var e in local)
            {
                if (!known.TryGetValue(e.Key, out string? before) || before != e.Value)
                {
                    mine[e.Key] = new SyncRec(e.Key, next, false, device, e.Value);
                    changed = true;
                }
            }
            if (tombstones)
            {
                foreach (string id in known.Keys)
                    if (!local.ContainsKey(id)) { mine[id] = new SyncRec(id, next, true, device, ""); changed = true; }
            }
            else
            {
                foreach (string id in mine.Keys.ToList())
                    if (!local.ContainsKey(id) && known.ContainsKey(id)) { mine.Remove(id); changed = true; }
            }
            if (mine.Count > maxOwn)
            {
                foreach (SyncRec r in mine.Values.OrderByDescending(x => x.Lamport).Skip(maxOwn).ToList())
                    mine.Remove(r.Id);
                changed = true;
            }
            var view = new Dictionary<string, SyncRec>(merged);
            foreach (SyncRec r in mine.Values)
                if (!view.TryGetValue(r.Id, out SyncRec? cur) || r.Lamport > cur.Lamport || (r.Lamport == cur.Lamport && string.CompareOrdinal(r.Device, cur.Device) >= 0))
                    view[r.Id] = r;
            var outp = new Dictionary<string, string>();
            foreach (SyncRec r in view.Values)
                if (!r.Deleted) outp[r.Id] = r.Payload;
            return new Result(outp, mine, new Dictionary<string, string>(outp), changed);
        }
    }
}
