using System;
using System.Linq;
using System.Text.Json.Nodes;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Orion.Sync;

namespace Orion
{
    // Settings → Sync: OrionX encrypted sync through the user's own Google Drive,
    // compatible with OrionX on Android.
    public sealed partial class SettingsPage
    {
        private TextBlock? _connectStatus;
        private bool _connectHooked;

        private static TextBlock Note(string text) => new()
        {
            Text = text,
            TextWrapping = TextWrapping.Wrap,
            FontSize = 13,
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
        };

        private void BuildOrionConnectPanel()
        {
            if (!_connectHooked)
            {
                _connectHooked = true;
                OrionConnect.StatusChanged += () => DispatcherQueue.TryEnqueue(() =>
                {
                    if (_connectStatus != null) _connectStatus.Text = OrionConnect.Status;
                });
            }
            OrionConnectPanel.Children.Clear();
            var p = OrionConnectPanel.Children;
            p.Add(new TextBlock { Text = "OrionX sync & hand-off", FontSize = 18, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold });
            p.Add(Note("Carry on where you left off on your phone and other computers. Everything is encrypted with your sync passphrase "
                + "before it leaves this computer and kept in a hidden OrionX folder in your own Google Drive; Google cannot read it. "
                + "Saved passwords and AI keys are never synced."));

            if (!OrionConnect.Configured)
            {
                p.Add(Note("Google sign-in is not configured in this build."));
                return;
            }

            if (!OrionConnect.SignedIn)
            {
                var signIn = new Button { Content = "Sign in with Google", Style = (Style)Application.Current.Resources["AccentButtonStyle"] };
                var msg = Note("");
                signIn.Click += async (_, _) =>
                {
                    signIn.IsEnabled = false;
                    msg.Text = "Finish signing in in your web browser…";
                    try { await OrionConnect.SignInAsync(); BuildOrionConnectPanel(); }
                    catch (Exception ex) { msg.Text = ex.Message; signIn.IsEnabled = true; }
                };
                p.Add(signIn);
                p.Add(msg);
                return;
            }

            if (!OrionConnect.Enabled)
            {
                p.Add(Note("Enter your sync passphrase. Use the same passphrase as on your other devices; on your first device, choose a new one (8+ characters). "
                    + "If you forget it, synced data cannot be recovered."));
                var pass = new PasswordBox { PlaceholderText = "Sync passphrase", MaxWidth = 360, HorizontalAlignment = HorizontalAlignment.Left };
                var unlock = new Button { Content = "Start syncing", Style = (Style)Application.Current.Resources["AccentButtonStyle"] };
                var msg = Note("");
                var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
                var signOut = new Button { Content = "Sign out of Google" };
                signOut.Click += (_, _) => { OrionConnect.TurnOff(true); BuildOrionConnectPanel(); };
                unlock.Click += async (_, _) =>
                {
                    if (pass.Password.Length < 8) { msg.Text = "The passphrase must be at least 8 characters."; return; }
                    unlock.IsEnabled = false;
                    msg.Text = "Unlocking sync…";
                    try
                    {
                        await OrionConnect.UnlockAsync(pass.Password);
                        pass.Password = "";
                        foreach (string c in OrionConnect.Categories) OrionConnect.SetCategory(c, true);
                        BuildOrionConnectPanel();
                        _ = OrionConnect.SyncNowAsync();
                    }
                    catch (WrongPassphraseException) { msg.Text = "Wrong passphrase for this Google account's OrionX data."; unlock.IsEnabled = true; }
                    catch (Exception ex) { msg.Text = ex.Message; unlock.IsEnabled = true; }
                };
                p.Add(pass);
                row.Children.Add(unlock);
                row.Children.Add(signOut);
                p.Add(row);
                p.Add(msg);
                return;
            }

            _connectStatus = Note(OrionConnect.Status);
            p.Add(_connectStatus);
            p.Add(new TextBlock { Text = "What should sync?", FontWeight = Microsoft.UI.Text.FontWeights.SemiBold, Margin = new Thickness(0, 6, 0, 0) });
            foreach (string c in OrionConnect.Categories)
            {
                string cat = c;
                var cb = new CheckBox { Content = OrionConnect.CategoryNames[cat], IsChecked = OrionConnect.Category(cat) };
                cb.Checked += (_, _) => { OrionConnect.SetCategory(cat, true); _ = OrionConnect.SyncNowAsync(); };
                cb.Unchecked += (_, _) => OrionConnect.SetCategory(cat, false);
                p.Add(cb);
            }
            p.Add(Note("Not on Windows yet: settings, website sign-ins (cookies), AI conversation, downloads list, scroll position and typed form text."));

            var name = new TextBox { Header = "This device's name", Text = OrionConnect.DeviceName, MaxWidth = 360, HorizontalAlignment = HorizontalAlignment.Left };
            name.LostFocus += (_, _) => { if (name.Text.Trim().Length > 0) OrionConnect.DeviceName = name.Text; };
            p.Add(name);

            var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            var now = new Button { Content = "Sync now", Style = (Style)Application.Current.Resources["AccentButtonStyle"] };
            now.Click += async (_, _) => { now.IsEnabled = false; await OrionConnect.SyncNowAsync(); now.IsEnabled = true; };
            var other = new Button { Content = "Tabs from other devices" };
            other.Click += async (_, _) => await ShowOtherDevicesAsync();
            buttons.Children.Add(now);
            buttons.Children.Add(other);
            p.Add(buttons);

            var off = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            var turnOff = new Button { Content = "Turn off sync" };
            turnOff.Click += (_, _) => { OrionConnect.TurnOff(false); BuildOrionConnectPanel(); };
            var forget = new Button { Content = "Delete this device's synced data" };
            forget.Click += async (_, _) =>
            {
                var confirm = new ContentDialog
                {
                    XamlRoot = XamlRoot,
                    Title = "Delete this device's synced data?",
                    Content = "Removes the files this computer uploaded to your Google Drive and turns sync off here. Other devices keep their own data.",
                    PrimaryButtonText = "Delete",
                    CloseButtonText = "Cancel",
                };
                if (await confirm.ShowAsync() != ContentDialogResult.Primary) return;
                try { await OrionConnect.ForgetThisDeviceAsync(); }
                catch (Exception ex) { if (_connectStatus != null) _connectStatus.Text = "Could not delete everything from Drive: " + ex.Message; }
                BuildOrionConnectPanel();
            };
            off.Children.Add(turnOff);
            off.Children.Add(forget);
            p.Add(off);
        }

        private async System.Threading.Tasks.Task ShowOtherDevicesAsync()
        {
            if (OrionConnect.OtherSessions.Count == 0) await OrionConnect.SyncNowAsync();
            var sessions = OrionConnect.OtherSessions;
            if (sessions.Count == 0)
            {
                await new ContentDialog
                {
                    XamlRoot = XamlRoot,
                    Title = "Tabs from other devices",
                    Content = "No other devices yet. Turn on sync with \"Open tabs\" on your phone or other computer, then tap Sync now there.",
                    CloseButtonText = "OK",
                }.ShowAsync();
                return;
            }
            JsonObject pick = sessions[0];
            if (sessions.Count > 1)
            {
                var lv = new ListView { SelectionMode = ListViewSelectionMode.Single };
                foreach (JsonObject s in sessions)
                {
                    int n = s["tabs"] is JsonArray a ? a.Count : 0;
                    long t = (long?)s["time"] ?? 0;
                    lv.Items.Add($"{(string?)s["name"] ?? "Device"} · {n} tabs · {DateTimeOffset.FromUnixTimeMilliseconds(t).ToLocalTime():ddd HH:mm}");
                }
                lv.SelectedIndex = 0;
                var d = new ContentDialog { XamlRoot = XamlRoot, Title = "Tabs from other devices", Content = lv, PrimaryButtonText = "Show tabs", CloseButtonText = "Cancel" };
                if (await d.ShowAsync() != ContentDialogResult.Primary) return;
                pick = sessions[Math.Max(0, lv.SelectedIndex)];
            }
            await OrionConnect.OfferHandoffAsync(pick, askFirst: false);
        }
    }
}
