using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Orion
{
    public sealed partial class StartPage : UserControl
    {
        public StartPage()
        {
            InitializeComponent();
            Loaded += (_, _) => LoadReferenceArtwork();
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
        private bool _aiDismissed;
        private void Home_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            if (HomeAiPanel != null)
                HomeAiPanel.Visibility = !_aiDismissed && e.NewSize.Width >= 1080 ? Visibility.Visible : Visibility.Collapsed;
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
        public event System.EventHandler<string>? ActionRequested;
        public event System.EventHandler<string>? AiRequested;
        public event System.EventHandler<string>? SearchRequested;
        public event System.EventHandler<string>? NavigateRequested;
    }
}
