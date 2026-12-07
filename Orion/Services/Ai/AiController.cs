// OrionX AI assistant UI for the Windows main window: floating "AI" button, chat panel, settings dialog.
// Built in code (no XAML) so it attaches to MainWindowContent's RootGrid with a single call.
using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;
using Windows.UI;

namespace Orion.Ai
{
    internal sealed class AiController : IAiHost
    {
        private const double FabSize = 54;

        private readonly MainWindowContent _content;
        private readonly Grid _root;
        private readonly AiSettings _settings = new();
        private readonly OrionAssistant _assistant;
        private readonly Microsoft.UI.Dispatching.DispatcherQueue _ui;

        private Border _fab = null!;
        private Border _panel = null!;
        private TextBlock _transcript = null!;
        private ScrollViewer _scroll = null!;
        private TextBox _input = null!;
        private Button _send = null!;
        private bool _moved;
        private Point _dragStart, _fabStart;
        private double _fabX = -1, _fabY = -1;

        // Windows has no private-window concept in the UI layer yet; wire this to the window's private flag
        // when one exists so the assistant stays off in private windows.
        public Func<bool> IsPrivateWindow { get; set; } = () => false;

        public AiController(MainWindowContent content, Grid rootGrid)
        {
            _content = content;
            _root = rootGrid;
            _ui = content.DispatcherQueue;
            _assistant = new OrionAssistant(this);
            Build();
            _fabX = _settings.GetInt("fab_x", -1);
            _fabY = _settings.GetInt("fab_y", -1);
            _root.SizeChanged += (_, _) => { PlaceFab(); };
            UpdateFab();
        }

        public bool CanControl => !IsPrivateWindow();

        // ---------- UI ----------
        private void Build()
        {
            var ring = new SolidColorBrush(Color.FromArgb(230, 140, 190, 255));
            var label = new TextBlock
            {
                Text = "AI",
                FontWeight = FontWeights.Black,
                FontSize = 20,
                Foreground = new SolidColorBrush(Color.FromArgb(255, 245, 250, 255)),
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            };
            _fab = new Border
            {
                Width = FabSize,
                Height = FabSize,
                CornerRadius = new CornerRadius(FabSize / 2),
                Background = new SolidColorBrush(Color.FromArgb(240, 26, 35, 51)),
                BorderBrush = ring,
                BorderThickness = new Thickness(2.5),
                HorizontalAlignment = HorizontalAlignment.Left,
                VerticalAlignment = VerticalAlignment.Top,
                Child = label,
                Visibility = Visibility.Collapsed,
            };
            Canvas.SetZIndex(_fab, 1000);
            Grid.SetRowSpan(_fab, 8);
            Grid.SetColumnSpan(_fab, 8);
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(_fab, "OrionX AI assistant. Click to open, drag to move");
            ToolTipService.SetToolTip(_fab, "OrionX AI assistant");
            _fab.PointerPressed += (s, e) =>
            {
                _fab.CapturePointer(e.Pointer);
                _dragStart = e.GetCurrentPoint(_root).Position;
                _fabStart = new Point(_fabX, _fabY);
                _moved = false;
            };
            _fab.PointerMoved += (s, e) =>
            {
                if (!_fab.PointerCaptures?.Any() ?? true) return;
                Point p = e.GetCurrentPoint(_root).Position;
                double dx = p.X - _dragStart.X, dy = p.Y - _dragStart.Y;
                if (Math.Abs(dx) > 6 || Math.Abs(dy) > 6) _moved = true;
                if (_moved) { _fabX = _fabStart.X + dx; _fabY = _fabStart.Y + dy; PlaceFab(); }
            };
            _fab.PointerReleased += (s, e) =>
            {
                _fab.ReleasePointerCapture(e.Pointer);
                if (_moved) { _settings.SetInt("fab_x", (int)_fabX); _settings.SetInt("fab_y", (int)_fabY); }
                else OpenPanel();
            };
            _root.Children.Add(_fab);

            // chat panel
            var title = new TextBlock { Text = "OrionX AI", FontSize = 18, FontWeight = FontWeights.SemiBold, VerticalAlignment = VerticalAlignment.Center };
            var gear = new Button { Content = "Settings" };
            gear.Click += async (_, _) => await ShowSettingsAsync();
            var close = new Button { Content = "✕" };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(close, "Close AI panel");
            close.Click += (_, _) => { _assistant.Stop(); _panel.Visibility = Visibility.Collapsed; UpdateFab(); };
            var head = new Grid { ColumnSpacing = 6 };
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.Children.Add(title);
            Grid.SetColumn(gear, 1); head.Children.Add(gear);
            Grid.SetColumn(close, 2); head.Children.Add(close);

            _transcript = new TextBlock { TextWrapping = TextWrapping.Wrap, IsTextSelectionEnabled = true, Padding = new Thickness(4) };
            _transcript.Text = "Ask a question about the page you are on, or tell me what to do. I ask before each browser action unless you changed that in Settings.";
            _scroll = new ScrollViewer { Content = _transcript, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };

            var chips = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            foreach (var (name, task) in new[]
            {
                ("Summarise page", "Summarise the page I am currently viewing."),
                ("Key points", "List the key points of the current page as bullets."),
                ("What is this site?", "Tell me what this website is and whether anything looks suspicious."),
            })
            {
                var b = new Button { Content = name };
                string t = task;
                b.Click += (_, _) => Submit(t);
                chips.Children.Add(b);
            }

            _input = new TextBox { PlaceholderText = "Ask, or tell it what to do in the browser", AcceptsReturn = false };
            _input.KeyDown += (_, e) => { if (e.Key == Windows.System.VirtualKey.Enter) SendClicked(); };
            _send = new Button { Content = "Send", Style = Application.Current.Resources.TryGetValue("AccentButtonStyle", out object? st) ? st as Style : null };
            _send.Click += (_, _) => SendClicked();
            var row = new Grid { ColumnSpacing = 6 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.Children.Add(_input);
            Grid.SetColumn(_send, 1); row.Children.Add(_send);

            var stack = new Grid { RowSpacing = 8, Padding = new Thickness(12) };
            stack.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            stack.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
            stack.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            stack.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            stack.Children.Add(head);
            Grid.SetRow(_scroll, 1); stack.Children.Add(_scroll);
            Grid.SetRow(chips, 2); stack.Children.Add(chips);
            Grid.SetRow(row, 3); stack.Children.Add(row);

            _panel = new Border
            {
                Width = 400,
                Height = 480,
                CornerRadius = new CornerRadius(14),
                Background = (Brush)Application.Current.Resources["SolidBackgroundFillColorBaseBrush"],
                BorderBrush = (Brush)Application.Current.Resources["CardStrokeColorDefaultBrush"],
                BorderThickness = new Thickness(1),
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Bottom,
                Margin = new Thickness(0, 0, 16, 16),
                Child = stack,
                Visibility = Visibility.Collapsed,
            };
            Canvas.SetZIndex(_panel, 1001);
            Grid.SetRowSpan(_panel, 8);
            Grid.SetColumnSpan(_panel, 8);
            _root.Children.Add(_panel);
        }

        private void PlaceFab()
        {
            double w = _root.ActualWidth, h = _root.ActualHeight;
            if (w <= 0 || h <= 0) return;
            if (_fabX < 0 || _fabY < 0) { _fabX = w - FabSize - 20; _fabY = h - FabSize - 90; }
            _fabX = Math.Clamp(_fabX, 0, Math.Max(0, w - FabSize));
            _fabY = Math.Clamp(_fabY, 0, Math.Max(0, h - FabSize));
            _fab.Margin = new Thickness(_fabX, _fabY, 0, 0);
        }

        /// <summary>Call on tab switch, settings change and when the window's private state changes.</summary>
        public void UpdateFab()
        {
            AiProvider p = _settings.Provider;
            bool show = _settings.Verified(p) && !IsPrivateWindow() && _panel.Visibility != Visibility.Visible;
            if (IsPrivateWindow()) { _assistant.Stop(); _panel.Visibility = Visibility.Collapsed; }
            _fab.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
            if (show) PlaceFab();
        }

        /// <summary>Toolbar entry point: open or close the assistant; first run goes to its settings.</summary>
        public async void Toggle()
        {
            if (IsPrivateWindow()) return;
            if (_panel.Visibility == Visibility.Visible)
            {
                _panel.Visibility = Visibility.Collapsed;
                UpdateFab();
                return;
            }
            if (!_settings.Verified(_settings.Provider)) { await ShowSettingsAsync(); return; }
            OpenPanel();
        }

        public async void OpenWithDraft(string prompt)
        {
            if (IsPrivateWindow()) return;
            if (!_settings.Verified(_settings.Provider))
            {
                await ShowSettingsAsync();
                return;
            }
            OpenPanel();
            if (!_assistant.Running && !string.IsNullOrWhiteSpace(prompt))
            {
                _input.Text = prompt;
                _input.SelectionStart = _input.Text.Length;
            }
        }

        private void OpenPanel()
        {
            if (IsPrivateWindow()) return;
            _panel.Visibility = Visibility.Visible;
            _fab.Visibility = Visibility.Collapsed;
            _input.Focus(FocusState.Programmatic);
        }

        private void SendClicked()
        {
            if (_assistant.Running) { _assistant.Stop(); return; }
            string t = _input.Text.Trim();
            _input.Text = "";
            Submit(t);
        }

        private async void Submit(string task)
        {
            if (task.Length == 0 || _assistant.Running) return;
            AiProvider p = _settings.Provider;
            string key = AiKeyStore.Load(p);
            if (key.Length == 0) { OnText("Add your API key in Settings first."); return; }
            string flag = "consent_" + OrionAssistant.ProviderId(p);
            if (!_settings.GetFlag(flag))
            {
                var dlg = new ContentDialog
                {
                    XamlRoot = _root.XamlRoot,
                    Title = $"Send data to {OrionAssistant.ProviderName(p)}?",
                    Content = "Your task and any page content you approve will be sent to the provider using your own API key and under their terms. OrionX never sees your key or data.",
                    PrimaryButtonText = "I understand",
                    CloseButtonText = "Cancel",
                };
                if (await dlg.ShowAsync() != ContentDialogResult.Primary) return;
                _settings.SetFlag(flag, true);
            }
            _send.Content = "Stop";
            string model = _settings.Model(p);
            _ = Task.Run(async () =>
            {
                await _assistant.RunAsync(p, model, key, task);
                _ui.TryEnqueue(() => _send.Content = "Send");
            });
        }

        // ---------- IAiHost ----------
        public AiMode GetMode(string tool) => _settings.Mode(tool);

        public void OnText(string line) => _ui.TryEnqueue(() =>
        {
            _transcript.Text += "\n\n" + line;
            _scroll.ChangeView(null, _scroll.ScrollableHeight + 1000, null);
        });

        public Task<bool> ApproveAsync(string tool, string detail)
        {
            var tcs = new TaskCompletionSource<bool>();
            if (!_ui.TryEnqueue(async () =>
            {
                var dlg = new ContentDialog
                {
                    XamlRoot = _root.XamlRoot,
                    Title = "Allow this browser action?",
                    Content = new TextBlock { Text = detail, TextWrapping = TextWrapping.Wrap },
                    PrimaryButtonText = "Allow once",
                    CloseButtonText = "Deny",
                    DefaultButton = ContentDialogButton.Close,
                };
                try { tcs.TrySetResult(await dlg.ShowAsync() == ContentDialogResult.Primary); }
                catch (Exception) { tcs.TrySetResult(false); }
            })) tcs.TrySetResult(false);
            return tcs.Task;
        }

        public Task<string> PerformAsync(string tool, JsonObject args)
        {
            var tcs = new TaskCompletionSource<string>();
            if (!_ui.TryEnqueue(async () =>
            {
                try { tcs.TrySetResult(await PerformOnUiAsync(tool, args)); }
                catch (Exception e) { tcs.TrySetResult("Tool error: " + e.Message); }
            })) tcs.TrySetResult("The window is closing; action not performed.");
            return tcs.Task;
        }

        private async Task<string> PerformOnUiAsync(string tool, JsonObject args)
        {
            if (IsPrivateWindow()) return "Not available in private windows.";
            var vm = _content.ViewModel;
            NativeWebView? wv = vm.ActiveTabViewModel?.NativeWebView;
            BrowserTab? tab = vm.ActiveTab;
            switch (tool)
            {
                case "browser_info":
                    return $"Current tab: {tab?.Title} — {tab?.Url} ({vm.ActiveGroupTabs?.Count ?? 0} tabs in this group)";
                case "tabs":
                    return string.Join("\n", (vm.ActiveGroupTabs ?? []).Select((t, i) => $"{i + 1}. {t.Title} — {t.Url}"));
                case "navigate":
                {
                    string url = args["url"]?.GetValue<string>() ?? "";
                    if (!url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) && !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                        return "Only http and https URLs are allowed.";
                    _content.NavigateToUrl(url);
                    return "Navigating to " + url;
                }
                case "back": wv?.GoBack(); return "Went back.";
                case "forward": wv?.GoForward(); return "Went forward.";
                case "reload": wv?.Reload(); return "Reloading.";
            }
            if (wv == null || tab == null) return "No page is open.";
            string a = args.ToJsonString();
            switch (tool)
            {
                case "page_text":
                    // The native backend only has fire-and-forget script execution. The earlier workaround that
                    // returned results through the tab title leaked page text into history/session, so reading
                    // page text stays disabled until the backend exports an evaluate-with-result call.
                    return "Reading page text is not available in this Windows build yet (backend update needed).";
                case "scroll":
                    wv.ExecuteJavaScript($"(function(a){{var d=a.direction,h=window.innerHeight*0.8;if(d==='top')window.scrollTo(0,0);else if(d==='bottom')window.scrollTo(0,document.body.scrollHeight);else window.scrollBy(0,d==='up'?-h:h);}})({a})");
                    return "Scroll command sent.";
                case "click":
                    wv.ExecuteJavaScript($"(function(a){{var t=a.target||'',el=null;try{{el=document.querySelector(t);}}catch(e){{}}if(!el){{var q=t.replace(/\"/g,'');el=document.evaluate('//*[self::a or self::button or self::input or @role=\"button\"][contains(normalize-space(.),\"'+q+'\") or contains(@value,\"'+q+'\")]',document,null,9,null).singleNodeValue;}}if(el){{el.scrollIntoView({{block:'center'}});el.click();}}}})({a})");
                    return "Click command sent (no result is returned on this build).";
                case "type":
                    wv.ExecuteJavaScript($"(function(a){{var el=null;try{{el=document.querySelector(a.target||'');}}catch(e){{}}if(el){{el.focus();el.value=a.text||'';el.dispatchEvent(new Event('input',{{bubbles:true}}));el.dispatchEvent(new Event('change',{{bubbles:true}}));}}}})({a})");
                    return "Type command sent (no result is returned on this build).";
                default:
                    await Task.CompletedTask;
                    return "Unknown tool";
            }
        }

        // ---------- settings ----------
        public async Task ShowSettingsAsync()
        {
            AiProvider[] providers = [AiProvider.Anthropic, AiProvider.OpenAI, AiProvider.Gemini];
            var provBox = new ComboBox { HorizontalAlignment = HorizontalAlignment.Stretch };
            foreach (var p in providers) provBox.Items.Add(OrionAssistant.ProviderName(p));
            provBox.SelectedIndex = (int)_settings.Provider;
            var status = new TextBlock { TextWrapping = TextWrapping.Wrap, Opacity = 0.8 };
            var keyBox = new PasswordBox { PlaceholderText = "Paste API key" };
            var save = new Button { Content = "Save and verify" };
            var remove = new Button { Content = "Remove key" };
            var modelBox = new ComboBox { IsEditable = true, HorizontalAlignment = HorizontalAlignment.Stretch };

            AiProvider Current() => providers[Math.Max(0, provBox.SelectedIndex)];
            void Sync()
            {
                AiProvider p = Current();
                bool has = AiKeyStore.Load(p).Length > 0;
                status.Text = !has ? "Not set" : _settings.Verified(p) ? "Verified. The AI button is available." : "Saved but not verified";
                modelBox.Items.Clear();
                modelBox.Items.Add(_settings.Model(p));
                modelBox.SelectedIndex = 0;
            }
            Sync();
            provBox.SelectionChanged += (_, _) => { _settings.Provider = Current(); Sync(); UpdateFab(); };
            modelBox.SelectionChanged += (_, _) =>
            {
                if (modelBox.SelectedItem is string m && m.Length > 0) _settings.Set("model_" + OrionAssistant.ProviderId(Current()), m);
            };
            modelBox.TextSubmitted += (_, e) => { if (e.Text.Length > 0) _settings.Set("model_" + OrionAssistant.ProviderId(Current()), e.Text); };
            save.Click += async (_, _) =>
            {
                AiProvider p = Current();
                string key = keyBox.Password;
                if (key.Length == 0) key = AiKeyStore.Load(p);
                if (key.Length == 0) { status.Text = "Paste a key first"; return; }
                if (!AiKeyStore.Save(p, key)) { status.Text = "Could not store the key in Windows Credential Locker"; return; }
                keyBox.Password = "";
                _settings.SetFlag("verified_" + OrionAssistant.ProviderId(p), false);
                status.Text = "Checking key…";
                try
                {
                    List<string> models = await OrionAssistant.ListModelsAsync(p, key);
                    _settings.SetFlag("verified_" + OrionAssistant.ProviderId(p), true);
                    status.Text = "Key verified. The AI button is now available.";
                    string cur = _settings.Model(p);
                    modelBox.Items.Clear();
                    foreach (string m in models) modelBox.Items.Add(m);
                    modelBox.SelectedItem = models.Contains(cur) ? cur : models[0];
                }
                catch (Exception e)
                {
                    status.Text = "Key not accepted: " + OrionAssistant.Scrub(e.Message, key);
                }
                UpdateFab();
            };
            remove.Click += (_, _) =>
            {
                AiProvider p = Current();
                AiKeyStore.Clear(p);
                _settings.SetFlag("verified_" + OrionAssistant.ProviderId(p), false);
                Sync();
                UpdateFab();
            };

            var body = new StackPanel { Spacing = 8, Width = 420 };
            body.Children.Add(new TextBlock
            {
                Text = "Uses your own API key and talks directly to the provider. OrionX has no server. The key is kept in Windows Credential Locker.",
                TextWrapping = TextWrapping.Wrap,
                Opacity = 0.8,
            });
            body.Children.Add(Heading("Provider")); body.Children.Add(provBox);
            body.Children.Add(Heading("API key")); body.Children.Add(status); body.Children.Add(keyBox);
            body.Children.Add(new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Children = { save, remove } });
            body.Children.Add(Heading("Model (fetched from the provider)")); body.Children.Add(modelBox);
            body.Children.Add(Heading("Action permissions"));
            body.Children.Add(new TextBlock
            {
                Text = "Ask: you approve each action. Block: never allowed. Always allow: runs without asking, so only use it if you trust the pages you visit (a page could try to steer the assistant).",
                TextWrapping = TextWrapping.Wrap,
                Opacity = 0.8,
            });
            string[] modeNames = ["Ask every time", "Block", "Always allow"];
            body.Children.Add(PermissionRow("All actions", null, modeNames));
            foreach (string t in OrionAssistant.ToolNames) body.Children.Add(PermissionRow(t, t, modeNames));

            var dialog = new ContentDialog
            {
                XamlRoot = _root.XamlRoot,
                Title = "OrionX AI assistant",
                Content = new ScrollViewer { Content = body, MaxHeight = 560 },
                CloseButtonText = "Done",
            };
            await dialog.ShowAsync();
            UpdateFab();
        }

        private static TextBlock Heading(string t) => new() { Text = t, FontWeight = FontWeights.SemiBold, Margin = new Thickness(0, 6, 0, 0) };

        private UIElement PermissionRow(string label, string? tool, string[] modeNames)
        {
            var row = new Grid { ColumnSpacing = 8 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.Children.Add(new TextBlock { Text = label, VerticalAlignment = VerticalAlignment.Center });
            var box = new ComboBox { MinWidth = 160 };
            foreach (string m in modeNames) box.Items.Add(m);
            if (tool != null) box.SelectedIndex = (int)_settings.Mode(tool);
            int applied = box.SelectedIndex;
            bool revert = false;
            void Apply(int mode)
            {
                applied = mode;
                foreach (string t in tool == null ? OrionAssistant.ToolNames : [tool]) _settings.SetInt("mode_" + t, mode);
            }
            box.SelectionChanged += (_, _) =>
            {
                if (revert) return;
                int mode = box.SelectedIndex;
                if (mode < 0) return;
                if (mode != (int)AiMode.Allow) { Apply(mode); return; }
                // Settings is already a ContentDialog (WinUI allows one at a time), so confirm in a flyout.
                var yes = new Button { Content = "Always allow" };
                var no = new Button { Content = "Cancel" };
                var flyout = new Flyout
                {
                    Content = new StackPanel
                    {
                        Spacing = 8,
                        MaxWidth = 320,
                        Children =
                        {
                            new TextBlock { Text = "Always allow without asking?", FontWeight = FontWeights.SemiBold },
                            new TextBlock
                            {
                                Text = "The assistant will run this without confirmation. A malicious web page could try to steer it. Only enable this if you trust the sites you browse.",
                                TextWrapping = TextWrapping.Wrap,
                            },
                            new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Children = { yes, no } },
                        },
                    },
                };
                bool confirmed = false;
                yes.Click += (_, _) => { confirmed = true; Apply(mode); flyout.Hide(); };
                no.Click += (_, _) => flyout.Hide();
                flyout.Closed += (_, _) =>
                {
                    if (confirmed) return;
                    revert = true;
                    box.SelectedIndex = applied;
                    revert = false;
                };
                flyout.ShowAt(box);
            };
            Grid.SetColumn(box, 1);
            row.Children.Add(box);
            return row;
        }
    }
}
