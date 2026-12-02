using System;
using System.IO;

namespace Orion
{
    /// <summary>
    /// Turns the command-line argument Windows passes when OrionX is the
    /// default browser (http/https URL, or a .htm/.html path from Explorer)
    /// into a URL to open. Switches (--x) and anything else are ignored.
    /// </summary>
    internal static class StartupLink
    {
        internal static string? FromArgs(string[] args)
        {
            foreach (string raw in args)
            {
                string a = raw.Trim().Trim('"');
                if (a.Length == 0 || a.StartsWith("-", StringComparison.Ordinal) || a.Length > 8192)
                    continue;
                if (Uri.TryCreate(a, UriKind.Absolute, out Uri? u))
                {
                    if (u.Scheme == Uri.UriSchemeHttp || u.Scheme == Uri.UriSchemeHttps)
                        return u.AbsoluteUri;
                    if (u.IsFile && IsHtml(u.LocalPath) && File.Exists(u.LocalPath))
                        return u.AbsoluteUri;
                    continue;
                }
                try
                {
                    string full = Path.GetFullPath(a);
                    if (IsHtml(full) && File.Exists(full))
                        return new Uri(full).AbsoluteUri;
                }
                catch (Exception) { }
            }
            return null;
        }

        private static bool IsHtml(string path)
        {
            string ext = Path.GetExtension(path).ToLowerInvariant();
            return ext is ".htm" or ".html" or ".xhtml";
        }
    }
}
