#pragma once
#include "ai/ai_ui.h"
struct _MainWindow;
typedef struct _MainWindow MainWindow;
namespace orionx::ai {
// Browser tools for the assistant, implemented on the window's current WebKitWebView.
std::unique_ptr<BrowserBridge> make_webkit_bridge(MainWindow* window);
}
