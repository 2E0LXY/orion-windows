using System;
using System.IO;
using System.Linq;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Orion
{
    // OrionX persistent left rail (reference design) and the one-off switch to the
    // reference layout (horizontal tabs in the title bar, Orion sidebar closed).
    public sealed partial class MainWindowContent
    {
        private DispatcherTimer? _railTimer;
        private static readonly SolidColorBrush RailActiveBorder = new(ColorHelper.FromArgb(255, 0xA4, 0x5E, 0xFF));
        private static readonly SolidColorBrush RailActiveBackground = new(ColorHelper.FromArgb(0x40, 0x2B, 0x49, 0x78));
        private static readonly SolidColorBrush RailIdle = new(Colors.Transparent);

        private void InitRail()
        {
            ApplyOrionXLayoutOnce();
            // Never leave a window with no tab: the strip would be empty and internal pages unreachable.
            ViewModel.EnsureActiveGroup();
            if (ViewModel.ActiveGroup != null && !ViewModel.ActiveGroup.Model.FlattenedTabs.Any())
                CreateNewTab(BrowserTab.StartPageUrl);
            _railTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
            _railTimer.Tick += (_, _) => UpdateRail();
            _railTimer.Start();
            UpdateRail();
        }

        /// <summary>The reference shell has horizontal tabs in the title bar and the left rail
        /// instead of the Orion sidebar. Applied once per profile; users can change it back.</summary>
        private void ApplyOrionXLayoutOnce()
        {
            try
            {
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "OrionX");
                string marker = Path.Combine(dir, $"layout-v1-{ViewModel.ActiveProfileId}");
                if (File.Exists(marker)) return;
                Directory.CreateDirectory(dir);
                File.WriteAllText(marker, DateTime.UtcNow.ToString("O"));
                OrionBackend.SetIntSetting(ViewModel.ActiveProfileId, "settings::tabs::tab_layout", "settings::tabs", "tab_layout",
                    (int)TabLayout.standard, (int)TabLayout.standard);
                ViewModel.TabLayout = TabLayout.standard;
                ViewModel.ShowSidebar = false;
            }
            catch (Exception) { /* best effort */ }
        }

        private void UpdateRail()
        {
            int count = 0;
            if (ViewModel.FlattenedActiveGroupTabs is System.Collections.IEnumerable tabs) foreach (object? _ in tabs) count++;
            RailTabCount.Text = count > 99 ? "99+" : count.ToString();
            RailTabCountBadge.Visibility = count > 0 ? Visibility.Visible : Visibility.Collapsed;
            RailDownloadsDot.Visibility = _activeDownloads.Count > 0 ? Visibility.Visible : Visibility.Collapsed;

            string url = ViewModel.ActiveTab?.Url ?? "";
            string active =
                BrowserTab.IsStartPageUrl(url) ? "home" :
                url.StartsWith("orion://settings", StringComparison.Ordinal) ? "settings" :
                url.StartsWith("orion://downloads", StringComparison.Ordinal) ? "downloads" :
                ViewModel.ShowSidebar && ViewModel.SelectedSidebarPage == SidebarPage.tabs ? "tabs" :
                ViewModel.ShowSidebar && ViewModel.SelectedSidebarPage == SidebarPage.bookmarks ? "bookmarks" : "";
            foreach (Button b in new[] { RailHome, RailTabs, RailBookmarks, RailHistory, RailDownloads, RailPasswords, RailSettings })
            {
                bool on = (string)b.Tag == active;
                b.BorderBrush = on ? RailActiveBorder : RailIdle;
                b.Background = on ? RailActiveBackground : RailIdle;
            }
        }

        private void Rail_Click(object sender, RoutedEventArgs e)
        {
            if (sender is not Button { Tag: string action }) return;
            switch (action)
            {
                case "home":
                    ViewModel.ShowSidebar = false;
                    NavigateToUrl(BrowserTab.StartPageUrl);
                    break;
                case "tabs":
                    ViewModel.ShowSidebar = false;
                    ToggleTabOverview();
                    break;
                case "bookmarks":
                {
                    SidebarPage page = SidebarPage.bookmarks;
                    bool open = ViewModel.ShowSidebar && ViewModel.SelectedSidebarPage == page;
                    ViewModel.SelectedSidebarPage = page;
                    ViewModel.ShowSidebar = !open;
                    break;
                }
                case "history": LibraryWindow.ShowHistory(profileId: ViewModel.ActiveProfileId); break;
                case "downloads": ViewModel.ShowSidebar = false; OpenDownloadsTab(); break;
                case "passwords": ViewModel.ShowSidebar = false; OpenSettingsTab("Passwords"); break;
                case "settings": ViewModel.ShowSidebar = false; OpenSettingsTab(); break;
            }
            UpdateRail();
        }

        private void HorizontalTabStrip_AddTabButtonClick(TabView sender, object args) =>
            CreateNewTab(ViewModel.ResolveNewTabUrl());
    }
}
