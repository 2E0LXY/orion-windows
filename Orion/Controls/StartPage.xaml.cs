using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Orion
{
    public sealed partial class StartPage : UserControl
    {
        public StartPage()
        {
            InitializeComponent();
            Loaded += (_, _) =>
            {
                LoadReferenceArtwork();
                BuildCustomShortcuts();
                SetGreeting();
                _ = RefreshWeatherAsync();
            };
        }

        private void LoadReferenceArtwork()
        {
            LoadAsset(ReferenceLandscape, "mountain-nebula.jpg");
            LoadAsset(ReferenceYouTubeLogo, "youtube.png");
            LoadAsset(ReferenceGmailLogo, "gmail.png");
            LoadAsset(ReferenceMapsLogo, "maps.png");
            LoadAsset(ReferenceBBCLogo, "bbc.png");
            LoadAsset(ReferenceAmazonLogo, "amazon.png");
        }

        private static void LoadAsset(Image image, string name)
        {
            string path = System.IO.Path.Combine(System.AppContext.BaseDirectory, "Assets", "Reference", name);
            if (!System.IO.File.Exists(path)) return;
            image.ImageOpened += (_, _) =>
            {
                image.Visibility = Visibility.Visible;
                if (image.Parent is Grid grid)
                {
                    foreach (var child in grid.Children)
                        if (child is FontIcon icon) icon.Visibility = Visibility.Collapsed;
                }
            };
            image.ImageFailed += (_, _) => image.Visibility = Visibility.Collapsed;
            image.Source = new Microsoft.UI.Xaml.Media.Imaging.BitmapImage(new System.Uri(path));
        }

        private void Favorite_Click(object sender, RoutedEventArgs e)
        {
            if (sender is Button { Tag: string url })
                NavigateRequested?.Invoke(this, url);
        }

        private void HomeSearch_Click(object sender, RoutedEventArgs e) => SubmitSearch();
        private void HomeSearch_KeyDown(object sender, Microsoft.UI.Xaml.Input.KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) { e.Handled = true; SubmitSearch(); }
        }
        private void SubmitSearch()
        {
            var query = HomeSearchBox.Text.Trim();
            if (query.Length > 0) SearchRequested?.Invoke(this, query);
        }
        private bool _aiDismissed, _aiSuppressed;
        private double _lastWidth;
        private void Home_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            _lastWidth = e.NewSize.Width;
            UpdateAiPanel();
        }
        private void UpdateAiPanel()
        {
            if (HomeAiPanel != null)
                HomeAiPanel.Visibility = !_aiDismissed && !_aiSuppressed && _lastWidth >= 1080 ? Visibility.Visible : Visibility.Collapsed;
        }
        public void HideOwnRail()
        {
            HomeRail.Visibility = Visibility.Collapsed;
            HomeRailColumn.Width = new GridLength(0);
        }

        public void SuppressAiPanel(bool suppressed)
        {
            _aiSuppressed = suppressed;
            UpdateAiPanel();
        }
        private void HideAi_Click(object sender, RoutedEventArgs e)
        {
            _aiDismissed = true;
            HomeAiPanel.Visibility = Visibility.Collapsed;
        }
        private void HomeAction_Click(object sender, RoutedEventArgs e)
        {
            if (sender is Button { Tag: string action }) ActionRequested?.Invoke(this, action);
        }
        private void AiPrompt_Click(object sender, RoutedEventArgs e)
        {
            if (sender is Button { Tag: string prompt })
            {
                HomeAiPrompt.Text = prompt + ": ";
                HomeAiPrompt.Focus(FocusState.Programmatic);
                HomeAiPrompt.SelectionStart = HomeAiPrompt.Text.Length;
            }
        }
        private void AiPrompt_KeyDown(object sender, Microsoft.UI.Xaml.Input.KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) { e.Handled = true; OpenAi_Click(sender, e); }
        }
        private void OpenAi_Click(object sender, RoutedEventArgs e)
            => AiRequested?.Invoke(this, HomeAiPrompt.Text.Trim());
        private void HomeAskAi_Click(object sender, RoutedEventArgs e)
            => AiRequested?.Invoke(this, HomeSearchBox.Text.Trim());

        private void SetGreeting()
        {
            string n = System.Environment.UserName ?? "";
            n = n.Split('.', ' ', '_')[0];
            AiGreeting.Text = n.Length is > 1 and < 20 && char.IsLetter(n[0])
                ? $"Hi {char.ToUpperInvariant(n[0])}{n[1..].ToLowerInvariant()} 👋"
                : "Hi 👋";
        }

        // ---------- custom shortcuts (Add tile) ----------
        private static string DataDir => System.IO.Path.Combine(System.Environment.GetFolderPath(System.Environment.SpecialFolder.LocalApplicationData), "OrionX");
        private static string ShortcutsPath => System.IO.Path.Combine(DataDir, $"shortcuts-{App.StartupProfileId}.json");
        private readonly System.Collections.Generic.List<UIElement> _customTiles = [];

        private static System.Collections.Generic.List<(string name, string url)> LoadShortcuts()
        {
            var list = new System.Collections.Generic.List<(string, string)>();
            try
            {
                if (System.Text.Json.Nodes.JsonNode.Parse(System.IO.File.ReadAllText(ShortcutsPath)) is System.Text.Json.Nodes.JsonArray a)
                    foreach (var n in a)
                        if (n is System.Text.Json.Nodes.JsonObject o && (string?)o["url"] is string u && (string?)o["name"] is string nm)
                            list.Add((nm, u));
            }
            catch (System.Exception) { /* none saved */ }
            return list;
        }

        private static void SaveShortcuts(System.Collections.Generic.List<(string name, string url)> list)
        {
            var a = new System.Text.Json.Nodes.JsonArray();
            foreach (var (name, url) in list) a.Add(new System.Text.Json.Nodes.JsonObject { ["name"] = name, ["url"] = url });
            try
            {
                System.IO.Directory.CreateDirectory(DataDir);
                System.IO.File.WriteAllText(ShortcutsPath, a.ToJsonString());
            }
            catch (System.Exception) { /* best effort */ }
        }

        private Button Tile(string label, UIElement icon)
        {
            var b = new Button { Style = (Style)Resources["ShortcutTile"] };
            var sp = new StackPanel { Spacing = 10 };
            sp.Children.Add(icon);
            sp.Children.Add(new TextBlock { Text = label, HorizontalAlignment = HorizontalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis, MaxWidth = 90 });
            b.Content = sp;
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(b, label);
            return b;
        }

        private void BuildCustomShortcuts()
        {
            foreach (var t in _customTiles) ShortcutTiles.Items.Remove(t);
            _customTiles.Clear();
            var list = LoadShortcuts();
            foreach (var (name, url) in list)
            {
                string letter = name.Length > 0 ? name[..1].ToUpperInvariant() : "?";
                var tile = Tile(name, new TextBlock { Text = letter, FontSize = 30, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold, HorizontalAlignment = HorizontalAlignment.Center, Foreground = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.ColorHelper.FromArgb(255, 0xB9, 0xC9, 0xFF)) });
                tile.Tag = url;
                tile.Click += Favorite_Click;
                string removeUrl = url;
                var menu = new MenuFlyout();
                var remove = new MenuFlyoutItem { Text = "Remove shortcut" };
                remove.Click += (_, _) => { var l = LoadShortcuts(); l.RemoveAll(x => x.url == removeUrl); SaveShortcuts(l); BuildCustomShortcuts(); };
                menu.Items.Add(remove);
                tile.ContextFlyout = menu;
                ToolTipService.SetToolTip(tile, url);
                _customTiles.Add(tile);
                ShortcutTiles.Items.Add(tile);
            }
            if (list.Count < 12)
            {
                var add = Tile("Add", new FontIcon { Glyph = "\uE710", FontSize = 30 });
                var nameBox = new TextBox { PlaceholderText = "Name", Header = "Shortcut name" };
                var urlBox = new TextBox { PlaceholderText = "https://", Header = "Address" };
                var err = new TextBlock { Foreground = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.ColorHelper.FromArgb(255, 0xFF, 0xB4, 0xA8)), TextWrapping = TextWrapping.Wrap, FontSize = 12 };
                var save = new Button { Content = "Add shortcut", Style = (Style)Application.Current.Resources["AccentButtonStyle"] };
                var panel = new StackPanel { Width = 260, Spacing = 10 };
                panel.Children.Add(nameBox); panel.Children.Add(urlBox); panel.Children.Add(save); panel.Children.Add(err);
                var fly = new Flyout { Content = panel };
                save.Click += (_, _) =>
                {
                    string u = urlBox.Text.Trim();
                    if (!u.Contains("://", System.StringComparison.Ordinal)) u = "https://" + u;
                    if (!System.Uri.TryCreate(u, System.UriKind.Absolute, out var uri) || (uri.Scheme != "https" && uri.Scheme != "http") || !uri.Host.Contains('.'))
                    {
                        err.Text = "Enter a web address such as bbc.co.uk";
                        return;
                    }
                    string nm = nameBox.Text.Trim();
                    if (nm.Length == 0) nm = uri.Host.StartsWith("www.", System.StringComparison.Ordinal) ? uri.Host[4..] : uri.Host;
                    var l = LoadShortcuts(); l.Add((nm, uri.ToString())); SaveShortcuts(l);
                    fly.Hide();
                    BuildCustomShortcuts();
                };
                add.Flyout = fly;
                _customTiles.Add(add);
                ShortcutTiles.Items.Add(add);
            }
        }

        // ---------- weather (opt-in, Open-Meteo, no key) ----------
        private static string WeatherPath => System.IO.Path.Combine(DataDir, "weather.json");
        private static readonly System.Net.Http.HttpClient WeatherHttp = new() { Timeout = System.TimeSpan.FromSeconds(15) };

        private async System.Threading.Tasks.Task RefreshWeatherAsync()
        {
            System.Text.Json.Nodes.JsonObject? loc = null;
            try { loc = System.Text.Json.Nodes.JsonNode.Parse(System.IO.File.ReadAllText(WeatherPath)) as System.Text.Json.Nodes.JsonObject; } catch (System.Exception) { }
            if (loc == null || loc["off"] is not null && (bool?)loc["off"] == true)
            {
                WeatherIcon.Text = "⛅";
                WeatherTemp.Text = loc == null ? "Weather" : "";
                WeatherPlace.Text = loc == null ? "Set location ⌄" : "Weather off ⌄";
                return;
            }
            double lat = (double?)loc["lat"] ?? 0, lon = (double?)loc["lon"] ?? 0;
            string place = (string?)loc["name"] ?? "";
            WeatherPlace.Text = place + " ⌄";
            try
            {
                string url = string.Create(System.Globalization.CultureInfo.InvariantCulture,
                    $"https://api.open-meteo.com/v1/forecast?latitude={lat:0.####}&longitude={lon:0.####}&current=temperature_2m,weather_code,is_day");
                var o = System.Text.Json.Nodes.JsonNode.Parse(await WeatherHttp.GetStringAsync(url)) as System.Text.Json.Nodes.JsonObject;
                var cur = o?["current"] as System.Text.Json.Nodes.JsonObject;
                if (cur == null) return;
                double t = (double?)cur["temperature_2m"] ?? double.NaN;
                int code = (int?)cur["weather_code"] ?? -1;
                bool day = ((int?)cur["is_day"] ?? 1) == 1;
                WeatherTemp.Text = double.IsNaN(t) ? "–" : $"{System.Math.Round(t):0}°C";
                WeatherIcon.Text = code switch
                {
                    0 => day ? "☀️" : "🌙",
                    1 or 2 => day ? "⛅" : "☁️",
                    3 => "☁️",
                    45 or 48 => "🌫️",
                    >= 51 and <= 67 or >= 80 and <= 82 => "🌧️",
                    >= 71 and <= 77 or 85 or 86 => "❄️",
                    >= 95 => "⛈️",
                    _ => "⛅",
                };
            }
            catch (System.Exception) { WeatherTemp.Text = "–"; }
        }

        private void WeatherPlace_KeyDown(object sender, Microsoft.UI.Xaml.Input.KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) { e.Handled = true; WeatherSet_Click(sender, e); }
        }

        private async void WeatherSet_Click(object sender, RoutedEventArgs e)
        {
            string q = WeatherPlaceBox.Text.Trim();
            if (q.Length < 2) { WeatherStatus.Text = "Type a town or city."; return; }
            WeatherStatus.Text = "Looking up…";
            try
            {
                string url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + System.Uri.EscapeDataString(q);
                var o = System.Text.Json.Nodes.JsonNode.Parse(await WeatherHttp.GetStringAsync(url)) as System.Text.Json.Nodes.JsonObject;
                if (o?["results"] is not System.Text.Json.Nodes.JsonArray r || r.Count == 0 || r[0] is not System.Text.Json.Nodes.JsonObject hit)
                {
                    WeatherStatus.Text = "Place not found.";
                    return;
                }
                string cc = ((string?)hit["country_code"] ?? "").ToUpperInvariant();
                if (cc == "GB") cc = "UK";
                var loc = new System.Text.Json.Nodes.JsonObject
                {
                    ["name"] = ((string?)hit["name"] ?? q) + (cc.Length > 0 ? ", " + cc : ""),
                    ["lat"] = (double?)hit["latitude"] ?? 0,
                    ["lon"] = (double?)hit["longitude"] ?? 0,
                };
                System.IO.Directory.CreateDirectory(DataDir);
                System.IO.File.WriteAllText(WeatherPath, loc.ToJsonString());
                WeatherStatus.Text = "";
                WeatherFlyout.Hide();
                await RefreshWeatherAsync();
            }
            catch (System.Exception) { WeatherStatus.Text = "Could not reach the weather service."; }
        }

        private async void WeatherOff_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                System.IO.Directory.CreateDirectory(DataDir);
                System.IO.File.WriteAllText(WeatherPath, "{\"off\":true}");
            }
            catch (System.Exception) { }
            WeatherFlyout.Hide();
            await RefreshWeatherAsync();
        }

        public event System.EventHandler<string>? ActionRequested;
        public event System.EventHandler<string>? AiRequested;
        public event System.EventHandler<string>? SearchRequested;
        public event System.EventHandler<string>? NavigateRequested;
    }
}
