// Persistent AI settings (non-secret) and key storage (Windows Credential Locker via PasswordVault).
using System;
using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using Windows.Security.Credentials;

namespace Orion.Ai
{
    internal static class AiKeyStore
    {
        private const string Resource = "OrionX AI";

        public static bool Save(AiProvider p, string key)
        {
            try
            {
                Clear(p);
                new PasswordVault().Add(new PasswordCredential(Resource, OrionAssistant.ProviderId(p), key));
                return true;
            }
            catch (Exception)
            {
                return false;
            }
        }

        public static string Load(AiProvider p)
        {
            try
            {
                var c = new PasswordVault().Retrieve(Resource, OrionAssistant.ProviderId(p));
                c.RetrievePassword();
                return c.Password ?? "";
            }
            catch (Exception)
            {
                return "";
            }
        }

        public static void Clear(AiProvider p)
        {
            try
            {
                var vault = new PasswordVault();
                vault.Remove(vault.Retrieve(Resource, OrionAssistant.ProviderId(p)));
            }
            catch (Exception)
            {
                // nothing stored
            }
        }
    }

    /// <summary>Small JSON file in %LOCALAPPDATA%\OrionX\ai.json. Never contains keys.</summary>
    internal sealed class AiSettings
    {
        private readonly string _path = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "OrionX", "ai.json");
        private JsonObject _data = new();

        public AiSettings()
        {
            try { _data = JsonNode.Parse(File.ReadAllText(_path)) as JsonObject ?? new JsonObject(); }
            catch (Exception) { _data = new JsonObject(); }
        }

        private void Save()
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
                File.WriteAllText(_path, _data.ToJsonString());
            }
            catch (Exception) { /* best effort */ }
        }

        public string GetString(string k, string def = "") => _data[k]?.GetValue<string>() ?? def;
        public void Set(string k, string v) { _data[k] = v; Save(); }
        public bool GetFlag(string k) => _data[k]?.GetValue<bool>() ?? false;
        public void SetFlag(string k, bool v) { _data[k] = v; Save(); }
        public int GetInt(string k, int def) => _data[k]?.GetValue<int>() ?? def;
        public void SetInt(string k, int v) { _data[k] = v; Save(); }

        public AiProvider Provider { get => (AiProvider)GetInt("provider", 0); set => SetInt("provider", (int)value); }
        public string Model(AiProvider p) => GetString("model_" + OrionAssistant.ProviderId(p), OrionAssistant.DefaultModel(p));
        public bool Verified(AiProvider p) => GetFlag("verified_" + OrionAssistant.ProviderId(p)) && AiKeyStore.Load(p).Length > 0;
        public AiMode Mode(string tool) => (AiMode)GetInt("mode_" + tool, 0);
    }
}
