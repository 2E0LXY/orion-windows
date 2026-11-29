using System;
using System.Collections.Generic;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Orion.Ai;

static class Program
{
    sealed class Host : IAiHost
    {
        public bool CanControl { get; set; } = true;
        public List<string> Lines = new();
        public Task<string> PerformAsync(string tool, JsonObject args) => Task.FromResult("ok");
        public Task<bool> ApproveAsync(string tool, string detail) => Task.FromResult(true);
        public AiMode GetMode(string tool) => AiMode.Ask;
        public void OnText(string line) => Lines.Add(line);
    }

    static int failures;
    static void Check(bool ok, string name) { if (!ok) { failures++; Console.WriteLine("FAIL " + name); } else Console.WriteLine("ok   " + name); }

    static async Task<int> Main()
    {
        Check(OrionAssistant.UrlAllowed("https://api.openai.com/v1/models"), "openai allowed");
        Check(OrionAssistant.UrlAllowed("https://api.anthropic.com/v1/messages"), "anthropic allowed");
        Check(OrionAssistant.UrlAllowed("https://generativelanguage.googleapis.com/v1beta/models"), "gemini allowed");
        Check(!OrionAssistant.UrlAllowed("https://evil.com/v1/"), "other host blocked");
        Check(!OrionAssistant.UrlAllowed("https://api.openai.com.evil.com/v1/"), "lookalike host blocked");
        Check(!OrionAssistant.UrlAllowed("http://api.openai.com/v1/models"), "plain http blocked");
        Check(OrionAssistant.Scrub("a SECRET b", "SECRET") == "a *** b", "scrub");
        Check(OrionAssistant.ToolNames.Length == 10, "ten tools");
        Check(OrionAssistant.DefaultModel(AiProvider.Gemini) == "gemini-2.5-flash", "default model");

        var h = new Host { CanControl = false };
        var a = new OrionAssistant(h);
        await a.RunAsync(AiProvider.Anthropic, "m", "k", "hello");
        Check(h.Lines.Count == 1 && h.Lines[0].Contains("private windows"), "private window refuses without network");
        Check(!a.Running, "running flag cleared");

        try { await OrionAssistant.ListModelsAsync(AiProvider.OpenAI, "bad-key-xyz"); Check(false, "list models should not succeed"); }
        catch (Exception e) { Check(!e.Message.Contains("bad-key-xyz"), "key not echoed in errors"); }
        return failures;
    }
}
