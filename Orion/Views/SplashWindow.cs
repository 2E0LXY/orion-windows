using System;
using System.Diagnostics;
using System.IO;
using Microsoft.UI;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Graphics;

namespace Orion
{
    /// <summary>
    /// Borderless OrionX logo shown while the core and engine load.
    /// Shown for at least MinVisible and closed by a 5 s safety timer even if
    /// startup stalls. Disabled with app setting settings::general::show_splash = 0.
    /// Never shown for CEF subprocesses (they exit in Program.Main before WinUI starts).
    /// </summary>
    internal sealed class SplashWindow
    {
        private static readonly TimeSpan MinVisible = TimeSpan.FromMilliseconds(800);
        private static readonly TimeSpan MaxVisible = TimeSpan.FromSeconds(5);
        private readonly Window _window = new();
        private readonly Stopwatch _shown = Stopwatch.StartNew();
        private bool _closed;

        internal static SplashWindow? ShowIfEnabled()
        {
            try
            {
                if (OrionBackend.GetAppSetting("settings::general::show_splash", "1") == "0")
                    return null;
                string image = Path.Combine(AppContext.BaseDirectory, "Assets", "splash.png");
                if (!File.Exists(image))
                    return null;
                var splash = new SplashWindow();
                splash.Show(image);
                return splash;
            }
            catch (Exception ex)
            {
                OrionBackend.LogWarning($"Splash: not shown: {ex.Message}");
                return null;
            }
        }

        private void Show(string image)
        {
            var grid = new Grid { Background = new SolidColorBrush(ColorHelper.FromArgb(255, 2, 2, 10)) };
            grid.Children.Add(new Image
            {
                Source = new BitmapImage(new Uri(image)),
                Stretch = Stretch.Uniform,
            });
            _window.Content = grid;
            _window.Title = "OrionX";

            AppWindow app = _window.AppWindow;
            if (app.Presenter is OverlappedPresenter p)
            {
                p.SetBorderAndTitleBar(false, false);
                p.IsResizable = false;
                p.IsMaximizable = false;
                p.IsMinimizable = false;
                p.IsAlwaysOnTop = true;
            }
            app.IsShownInSwitchers = false;
            DisplayArea area = DisplayArea.GetFromWindowId(app.Id, DisplayAreaFallback.Primary);
            double scale = area.WorkArea.Width > 2400 ? 1.5 : 1.0;
            int w = (int)(640 * scale), h = (int)(360 * scale);
            app.MoveAndResize(new RectInt32(
                area.WorkArea.X + (area.WorkArea.Width - w) / 2,
                area.WorkArea.Y + (area.WorkArea.Height - h) / 2, w, h));
            _window.Activate();

            var safety = _window.DispatcherQueue.CreateTimer();
            safety.Interval = MaxVisible;
            safety.IsRepeating = false;
            safety.Tick += (_, _) => Close();
            safety.Start();
        }

        /// <summary>Close once the main window is up, after the minimum display time.</summary>
        internal void CloseWhenReady()
        {
            TimeSpan left = MinVisible - _shown.Elapsed;
            if (left <= TimeSpan.Zero)
            {
                Close();
                return;
            }
            var t = _window.DispatcherQueue.CreateTimer();
            t.Interval = left;
            t.IsRepeating = false;
            t.Tick += (_, _) => Close();
            t.Start();
        }

        private void Close()
        {
            if (_closed)
                return;
            _closed = true;
            try { _window.Close(); } catch (Exception) { }
        }
    }
}
