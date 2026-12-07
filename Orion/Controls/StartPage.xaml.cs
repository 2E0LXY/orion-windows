using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Orion
{
    public sealed partial class StartPage : UserControl
    {
        public StartPage()
        {
            InitializeComponent();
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
        public event System.EventHandler<string>? SearchRequested;
        public event System.EventHandler<string>? NavigateRequested;
    }
}
