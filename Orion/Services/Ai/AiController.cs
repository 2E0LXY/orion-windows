// OrionX AI assistant UI for the Windows main window: floating "AI" button, docked right-hand sidebar for
// quick replies, answer card docked above the page for page/search questions, settings dialog.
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
        private const double SidebarWidth = 320;

        private readonly MainWindowContent _content;
        private readonly Grid _root;
        private readonly AiSettings _settings = new();
        private readonly OrionAssistant _assistant;
        private readonly Microsoft.UI.Dispatching.DispatcherQueue _ui;

        private Border _fab = null!;
        private Border _panel = null!;          // docked right-hand sidebar: simple replies
        private TextBlock _transcript = null!;
        private ScrollViewer _scroll = null!;
        private TextBox _input = null!;
        private Button _send = null!;
        private TextBlock _status = null!;
        private Border _card = null!;           // answer docked above the page: page / search questions
        private TextBlock _cardText = null!;
        private TextBlock _cardTitle = null!;
        private ScrollViewer _cardScroll = null!;
        private double _cardHeight = -1;
        private bool _moved;
        private Point _dragStart, _fabStart;
        private double _fabX = -1, _fabY = -1;

        // Where the current run's output goes. A run starts in the sidebar and moves to the
        // page card as soon as it is about the page (page chips, or it reads/opens pages).
        private bool _runOnPage;
        private string _conversation = "";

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
            _cardHeight = _settings.GetInt("card_h", -1);
            _root.SizeChanged += (_, _) => { PlaceFab(); ApplyLayout(); };
            UpdateFab();
        }

        public bool CanControl => !IsPrivateWindow();

        private static Brush Res(string key, Color fallback) =>
            Application.Current.Resources.TryGetValue(key, out object? b) && b is Brush br ? br : new SolidColorBrush(fallback);

        private static LinearGradientBrush Glow() => new()
        {
            StartPoint = new Point(0, 0),
            EndPoint = new Point(1, 1),
            GradientStops =
            {
                new GradientStop { Color = Color.FromArgb(255, 0x55, 0xC8, 0xFF), Offset = 0 },
                new GradientStop { Color = Color.FromArgb(255, 0xA4, 0x5E, 0xFF), Offset = 1 },
            },
        };

        private FrameworkElement? ContentArea => _content.FindName("SidebarSplitView") as FrameworkElement;

        // ---------- UI ----------
        private void Build()
        {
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
                BorderBrush = Glow(),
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

            BuildSidebar();
            BuildCard();
        }

        private static Button IconButton(string glyph, string name, RoutedEventHandler click)
        {
            var b = new Button { Content = new FontIcon { Glyph = glyph, FontSize = 14 }, Background = new SolidColorBrush(Colors.Transparent), BorderThickness = new Thickness(0), Padding = new Thickness(8) };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(b, name);
            ToolTipService.SetToolTip(b, name);
            b.Click += click;
            return b;
        }

        private void BuildSidebar()
        {
            var title = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, VerticalAlignment = VerticalAlignment.Center };
            title.Children.Add(new FontIcon { Glyph = "", FontSize = 20, Foreground = new SolidColorBrush(Color.FromArgb(255, 0x8F, 0xA8, 0xFF)) });
            title.Children.Add(new TextBlock { Text = "OrionX AI", FontSize = 20, FontWeight = FontWeights.SemiBold });
            var head = new Grid { ColumnSpacing = 2 };
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.Children.Add(title);
            var gear = IconButton("", "AI settings", async (_, _) => await ShowSettingsAsync());
            var close = IconButton("", "Close AI panel", (_, _) => ClosePanel());
            Grid.SetColumn(gear, 1); head.Children.Add(gear);
            Grid.SetColumn(close, 2); head.Children.Add(close);

            _transcript = new TextBlock { TextWrapping = TextWrapping.Wrap, IsTextSelectionEnabled = true, Padding = new Thickness(2, 4, 2, 4), LineHeight = 21 };
            _transcript.Inlines.Add(new Microsoft.UI.Xaml.Documents.Run { Text = "Ask anything. Quick answers appear here; answers about the page or search results appear at the top of the page.", Foreground = Res("TextFillColorSecondaryBrush", Colors.Gray) });
            _scroll = new ScrollViewer { Content = _transcript, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };

            var chips = new StackPanel { Spacing = 6 };
            foreach (var (glyph, name, task) in new[]
            {
                ("", "Summarise this page", "Summarise the page I am currently viewing."),
                ("", "Explain in simple terms", "Explain the page I am viewing in simple terms."),
                ("", "Find and compare", "Compare the main options on this page or in these search results, with a short table."),
                ("", "Write or rewrite text", ""),
                ("", "Answer a question", ""),
            })
            {
                var sp = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
                sp.Children.Add(new FontIcon { Glyph = glyph, FontSize = 16, Foreground = new SolidColorBrush(Color.FromArgb(255, 0x8B, 0xBD, 0xFF)) });
                sp.Children.Add(new TextBlock { Text = name, FontSize = 14 });
                var b = new Button { Content = sp, HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Left, MinHeight = 40, CornerRadius = new CornerRadius(10), BorderThickness = new Thickness(1) };
                string t = task, n = name;
                b.Click += (_, _) =>
                {
                    if (t.Length > 0) Submit(t, onPage: true);
                    else { _input.Text = n == "Write or rewrite text" ? "Rewrite this: " : ""; _input.Focus(FocusState.Programmatic); _input.SelectionStart = _input.Text.Length; }
                };
                chips.Children.Add(b);
            }

            _input = new TextBox { PlaceholderText = "Ask OrionX AI…", AcceptsReturn = false, CornerRadius = new CornerRadius(18), Padding = new Thickness(14, 8, 14, 8) };
            _input.KeyDown += (_, e) => { if (e.Key == Windows.System.VirtualKey.Enter) SendClicked(); };
            _send = new Button { Content = new FontIcon { Glyph = "", FontSize = 16 }, CornerRadius = new CornerRadius(18), Width = 40, Height = 36, Padding = new Thickness(0), Background = Glow() };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(_send, "Send");
            _send.Click += (_, _) => SendClicked();
            var row = new Grid { ColumnSpacing = 6 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.Children.Add(_input);
            Grid.SetColumn(_send, 1); row.Children.Add(_send);
            _status = new TextBlock { FontSize = 12, Foreground = Res("TextFillColorSecondaryBrush", Colors.Gray), TextWrapping = TextWrapping.Wrap };

            var stack = new Grid { RowSpacing = 10, Padding = new Thickness(14) };
            for (int i = 0; i < 5; i++) stack.RowDefinitions.Add(new RowDefinition { Height = i == 1 ? new GridLength(1, GridUnitType.Star) : GridLength.Auto });
            stack.Children.Add(head);
            Grid.SetRow(_scroll, 1); stack.Children.Add(_scroll);
            Grid.SetRow(chips, 2); stack.Children.Add(chips);
            Grid.SetRow(_status, 3); stack.Children.Add(_status);
            Grid.SetRow(row, 4); stack.Children.Add(row);

            _panel = new Border
            {
                Width = SidebarWidth,
                CornerRadius = new CornerRadius(18),
                Background = Res("OrionXToolbarBrush", Color.FromArgb(255, 0x0E, 0x14, 0x28)),
                BorderBrush = Glow(),
                BorderThickness = new Thickness(1.5),
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Stretch,
                Margin = new Thickness(0, 8, 8, 8),
                Child = stack,
                Visibility = Visibility.Collapsed,
            };
            Canvas.SetZIndex(_panel, 1001);
            Grid.SetRow(_panel, 2);
            _root.Children.Add(_panel);
        }

        private void BuildCard()
        {
            _cardTitle = new TextBlock { FontSize = 14, FontWeight = FontWeights.SemiBold, VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis };
            var icon = new FontIcon { Glyph = "", FontSize = 16, Foreground = new SolidColorBrush(Color.FromArgb(255, 0x8F, 0xA8, 0xFF)) };
            var head = new Grid { ColumnSpacing = 8 };
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            head.Children.Add(icon);
            Grid.SetColumn(_cardTitle, 1); head.Children.Add(_cardTitle);
            var copy = IconButton("", "Copy answer", (_, _) =>
            {
                var dp = new Windows.ApplicationModel.DataTransfer.DataPackage();
                dp.SetText(_cardText.Text);
                Windows.ApplicationModel.DataTransfer.Clipboard.SetContent(dp);
            });
            var stop = IconButton("", "Stop", (_, _) => _assistant.Stop());
            var close = IconButton("", "Close answer", (_, _) => CloseCard());
            Grid.SetColumn(copy, 2); head.Children.Add(copy);
            Grid.SetColumn(stop, 3); head.Children.Add(stop);
            Grid.SetColumn(close, 4); head.Children.Add(close);

            _cardText = new TextBlock { TextWrapping = TextWrapping.Wrap, IsTextSelectionEnabled = true, FontSize = 15, LineHeight = 22 };
            _cardScroll = new ScrollViewer { Content = _cardText, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Padding = new Thickness(0, 0, 8, 0) };

            // resize grip along the bottom edge
            var grip = new Border { Height = 10, Background = new SolidColorBrush(Colors.Transparent), HorizontalAlignment = HorizontalAlignment.Stretch };
            var gripLine = new Border { Width = 44, Height = 4, CornerRadius = new CornerRadius(2), Background = Res("TextFillColorTertiaryBrush", Colors.Gray), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            grip.Child = gripLine;
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(grip, "Drag to resize the answer");
            double startY = 0, startH = 0;
            grip.PointerPressed += (_, e) => { grip.CapturePointer(e.Pointer); startY = e.GetCurrentPoint(_root).Position.Y; startH = _card.ActualHeight; };
            grip.PointerMoved += (_, e) =>
            {
                if (!grip.PointerCaptures?.Any() ?? true) return;
                double h = startH + (e.GetCurrentPoint(_root).Position.Y - startY);
                double max = Math.Max(120, (ContentArea?.ActualHeight ?? _root.ActualHeight) + (_card.Visibility == Visibility.Visible ? _card.ActualHeight : 0) - 120);
                _cardHeight = Math.Clamp(h, 90, max);
                ApplyLayout();
            };
            grip.PointerReleased += (_, e) => { grip.ReleasePointerCapture(e.Pointer); _settings.SetInt("card_h", (int)_cardHeight); };

            var g = new Grid { RowSpacing = 6, Padding = new Thickness(16, 10, 16, 0) };
            g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            g.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
            g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            g.Children.Add(head);
            Grid.SetRow(_cardScroll, 1); g.Children.Add(_cardScroll);
            Grid.SetRow(grip, 2); g.Children.Add(grip);

            _card = new Border
            {
                Background = Res("OrionXToolbarBrush", Color.FromArgb(255, 0x0E, 0x14, 0x28)),
                BorderBrush = Glow(),
                BorderThickness = new Thickness(1.5),
                CornerRadius = new CornerRadius(14),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                VerticalAlignment = VerticalAlignment.Top,
                Margin = new Thickness(8, 8, 8, 0),
                Child = g,
                Visibility = Visibility.Collapsed,
            };
            Canvas.SetZIndex(_card, 1001);
            Grid.SetRow(_card, 2);
            _root.Children.Add(_card);
        }

        /// <summary>Docks the sidebar and the page answer: the web content shrinks instead of being covered
        /// (the native page HWND follows the content area's layout).</summary>
        private void ApplyLayout()
        {
            FrameworkElement? area = ContentArea;
            bool side = _panel.Visibility == Visibility.Visible;
            bool card = _card.Visibility == Visibility.Visible;
            double rowH = (area?.ActualHeight ?? 0) + (area?.Margin.Top ?? 0);
            if (_cardHeight <= 0) _cardHeight = Math.Max(160, rowH * 0.38);
            double ch = card ? Math.Min(_cardHeight, Math.Max(120, rowH - 140)) : 0;
            _card.Height = ch;
            double rail = (_content.FindName("OrionXRail") as FrameworkElement)?.ActualWidth ?? 0;
            _card.Margin = new Thickness(rail + 8, 8, side ? SidebarWidth + 16 : 8, 0);
            if (area != null)
                area.Margin = new Thickness(0, card ? ch + 16 : 0, side ? SidebarWidth + 16 : 0, 0);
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
            if (IsPrivateWindow()) { _assistant.Stop(); ClosePanel(); CloseCard(); }
            _fab.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
            if (show) PlaceFab();
        }

        /// <summary>Tab switch: an answer about one page should not sit above another.</summary>
        public void OnActiveTabChanged()
        {
            if (!_assistant.Running) CloseCard();
        }

        /// <summary>Toolbar entry point: open or close the assistant; first run goes to its settings.</summary>
        public async void Toggle()
        {
            if (IsPrivateWindow()) return;
            if (_panel.Visibility == Visibility.Visible) { ClosePanel(); return; }
            if (!_settings.Verified(_settings.Provider)) { await ShowSettingsAsync(); return; }
            OpenPanel();
        }

        /// <summary>Start page: the user typed a question and pressed the AI button / Enter.</summary>
        public async void Ask(string prompt)
        {
            if (IsPrivateWindow()) return;
            if (!_settings.Verified(_settings.Provider)) { await ShowSettingsAsync(); return; }
            OpenPanel();
            if (!string.IsNullOrWhiteSpace(prompt)) Submit(prompt.Trim(), onPage: false);
        }

        public async void OpenWithDraft(string prompt)
        {
            if (IsPrivateWindow()) return;
            if (!_settings.Verified(_settings.Provider)) { await ShowSettingsAsync(); return; }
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
            _content.OnAiSidebarChanged(true);
            ApplyLayout();
            _input.Focus(FocusState.Programmatic);
        }

        private void ClosePanel()
        {
            _panel.Visibility = Visibility.Collapsed;
            _content.OnAiSidebarChanged(false);
            ApplyLayout();
            UpdateFab();
        }

        private void ShowCard(string title)
        {
            _cardTitle.Text = title;
            _cardText.Inlines.Clear();
            _card.Visibility = Visibility.Visible;
            ApplyLayout();
        }

        private void CloseCard()
        {
            if (_card == null) return;
            _card.Visibility = Visibility.Collapsed;
            ApplyLayout();
        }

        private void SendClicked()
        {
            if (_assistant.Running) { _assistant.Stop(); return; }
            string t = _input.Text.Trim();
            _input.Text = "";
            Submit(t, onPage: false);
        }

        private static bool IsSearchPage(string? url)
        {
            if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? u)) return false;
            string h = u.Host.ToLowerInvariant();
            bool engine = h.Contains("google.") || h.EndsWith("bing.com") || h.EndsWith("duckduckgo.com") || h.EndsWith("startpage.com")
                || h == "search.brave.com" || h.EndsWith("ecosia.org") || h.EndsWith("kagi.com") || h.Contains("search.yahoo.");
            return engine && System.Web.HttpUtility.ParseQueryString(u.Query) is { } q && !string.IsNullOrEmpty(q["q"] ?? q["query"] ?? q["p"]);
        }

        private async void Submit(string task, bool onPage)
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
            string url = _content.ViewModel.ActiveTab?.Url ?? "";
            bool onWeb = url.StartsWith("http", StringComparison.OrdinalIgnoreCase);
            _runOnPage = onPage && onWeb;
            if (_runOnPage) ShowCard(IsSearchPage(url) ? "OrionX AI · about these results" : "OrionX AI · about this page");
            _send.Content = new FontIcon { Glyph = "", FontSize = 16 };
            _status.Text = "Working…";
            string model = _settings.Model(p);
            string context = _conversation.Length > 4000 ? _conversation[^4000..] : _conversation;
            string where = onWeb ? $"\n\n(The user is on: {url})" : "";
            string full = (context.Length > 0 ? "Earlier conversation, for context only:\n" + context + "\n\nNew request: " : "") + task + where;
            _ = Task.Run(async () =>
            {
                await _assistant.RunAsync(p, model, key, full, displayTask: task);
                _ui.TryEnqueue(() =>
                {
                    _send.Content = new FontIcon { Glyph = "", FontSize = 16 };
                    _status.Text = "";
                });
            });
        }

        // ---------- IAiHost ----------
        public AiMode GetMode(string tool) => _settings.Mode(tool);

        private static string StepText(string tool) => tool switch
        {
            "page_text" => "📄 Read the page",
            "navigate" => "↗ Opened a page",
            "tabs" or "browser_info" => "🗂 Checked open tabs",
            "click" => "👆 Clicked on the page",
            "type" => "⌨ Typed into the page",
            "scroll" => "↕ Scrolled",
            "back" or "forward" or "reload" => "↺ " + char.ToUpperInvariant(tool[0]) + tool[1..],
            _ => "⚙ " + tool,
        };

        private static void Append(TextBlock target, string text, Brush? fg = null, double size = 0, bool bold = false)
        {
            if (target.Inlines.Count > 0) target.Inlines.Add(new Microsoft.UI.Xaml.Documents.LineBreak());
            var run = new Microsoft.UI.Xaml.Documents.Run { Text = text };
            if (fg != null) run.Foreground = fg;
            if (size > 0) run.FontSize = size;
            if (bold) run.FontWeight = FontWeights.SemiBold;
            target.Inlines.Add(run);
        }

        public void OnText(string line) => _ui.TryEnqueue(() =>
        {
            Brush muted = Res("TextFillColorSecondaryBrush", Colors.Gray);
            if (line.StartsWith("You: ", StringComparison.Ordinal))
            {
                _conversation += "\n" + line;
                if (_runOnPage) Append(_cardText, line[5..], muted, 13, bold: true);
                if (_transcript.Inlines.Count > 0) Append(_transcript, "");
                Append(_transcript, line[5..], null, 0, bold: true);
            }
            else if (line.StartsWith("→ ", StringComparison.Ordinal))
            {
                string tool = line[2..].Trim();
                bool webNow = (_content.ViewModel.ActiveTab?.Url ?? "").StartsWith("http", StringComparison.OrdinalIgnoreCase);
                if (!_runOnPage && (tool == "navigate" || (tool == "page_text" && webNow)))
                {
                    _runOnPage = true;
                    ShowCard("OrionX AI · from the web");
                    Append(_transcript, "↑ Answer shown above the page", muted, 12);
                }
                Append(_runOnPage ? _cardText : _transcript, StepText(tool), muted, 12);
            }
            else
            {
                if (!line.StartsWith("Error", StringComparison.Ordinal) && !line.StartsWith("Stopped", StringComparison.Ordinal))
                    _conversation += "\nAssistant: " + line;
                Append(_runOnPage ? _cardText : _transcript, line);
                if (_runOnPage && (line.StartsWith("Error", StringComparison.Ordinal) || line.StartsWith("Stopped", StringComparison.Ordinal)))
                    Append(_transcript, line, muted, 12);
            }
            if (_conversation.Length > 12000) _conversation = _conversation[^8000..];
            _scroll.ChangeView(null, _scroll.ScrollableHeight + 1000, null);
            _cardScroll.ChangeView(null, _cardScroll.ScrollableHeight + 1000, null);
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
                {
                    // Evaluate-with-result (DevTools Runtime.evaluate under Blink). Search result pages also
                    // return their result links so answers can cite them.
                    const string js = "(()=>{const res=[];const seen=new Set();for(const h of document.querySelectorAll('a h3, li.b_algo h2 a, article h2 a, a[data-testid=\\'result-title-a\\']')){const a=h.closest('a')||h;if(!a.href||seen.has(a.href))continue;seen.add(a.href);res.push({title:(h.innerText||'').trim(),url:a.href});if(res.length>=10)break;}const t=(document.body?document.body.innerText:'').replace(/\\n{3,}/g,'\\n\\n');return {title:document.title,url:location.href,results:res,text:t.slice(0,15000)};})()";
                    string? json = await wv.EvaluateAsync(js);
                    if (json == null) return "Could not read the page (it may still be loading, or the engine does not support it).";
                    try
                    {
                        var o = JsonNode.Parse(json) as JsonObject;
                        var sb = new System.Text.StringBuilder();
                        sb.Append("Title: ").AppendLine((string?)o?["title"] ?? "");
                        sb.Append("URL: ").AppendLine((string?)o?["url"] ?? "");
                        if (o?["results"] is JsonArray r && r.Count > 0)
                        {
                            sb.AppendLine("Search results:");
                            int i = 1;
                            foreach (var n in r) sb.Append(i++).Append(". ").Append((string?)n?["title"]).Append(" — ").AppendLine((string?)n?["url"]);
                        }
                        sb.AppendLine().AppendLine((string?)o?["text"] ?? "");
                        return sb.ToString();
                    }
                    catch (JsonException) { return "Could not read the page."; }
                }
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
