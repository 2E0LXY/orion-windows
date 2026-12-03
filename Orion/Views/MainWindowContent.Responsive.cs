using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Orion
{
    // Narrow windows: drop secondary toolbar buttons (all reachable from the
    // menu or a shortcut) so the address bar keeps a usable width instead of
    // collapsing to a sliver.
    public sealed partial class MainWindowContent
    {
        private double _responsiveWidth = -1;

        private void InitResponsiveToolbar()
        {
            SizeChanged += (_, e) => ApplyResponsiveToolbar(e.NewSize.Width);
        }

        private void ApplyResponsiveToolbar(double width)
        {
            if (width <= 0 || width == _responsiveWidth)
                return;
            _responsiveWidth = width;
            // Widths are effective pixels; thresholds lose ~36 epx per step.
            Show(HistoryToolbarButton, width >= 1100);   // Ctrl+H, menu
            Show(ExtensionsButton, width >= 1060);       // menu
            Show(TabOverviewButton, width >= 1000);      // Ctrl+Shift+\, tab strip
            Show(NewTabToolbarButton, width >= 940);     // Ctrl+T, tab strip "+"
            Show(BookmarkToolbarButton, width >= 880);   // Ctrl+D
            Show(TabGroupSwitcherButton, width >= 820);
            Show(HomeToolbarButton, width >= 760);       // Ctrl+Shift+H
            Show(ForwardButton, width >= 700);           // Alt+Right
        }

        private static void Show(UIElement? e, bool visible)
        {
            if (e != null)
                e.Visibility = visible ? Visibility.Visible : Visibility.Collapsed;
        }
    }
}
