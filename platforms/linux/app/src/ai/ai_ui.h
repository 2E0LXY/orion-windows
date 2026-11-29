// GTK4 UI for the OrionX AI assistant: floating "AI" button, chat panel, settings page.
// Pure GTK/libadwaita, no WebKit dependency; the browser side is supplied through BrowserBridge.
#pragma once
#include <gtk/gtk.h>
#include <memory>
#include <string>
#include "ai/orion_assistant.h"

namespace orionx::ai {

// Implemented by the main window. All methods are called on the GTK main thread.
struct BrowserBridge {
  virtual ~BrowserBridge() = default;
  virtual bool is_private() = 0;
  // Runs a tool and calls done(result) on the main thread (page scripting is asynchronous).
  virtual void perform(const std::string& tool, const std::string& args_json, std::function<void(std::string)> done) = 0;
  virtual GtkWindow* window() = 0;
};

class AiUi {
 public:
  // overlay: the main window's GtkOverlay; the button is added as an overlay child.
  AiUi(GtkOverlay* overlay, BrowserBridge* bridge);
  ~AiUi();
  void refresh_visibility();        // call on tab switch / private change / settings change
  void show_settings();             // AdwDialog-less modal window
  Provider provider() const { return provider_; }
 private:
  struct Impl;
  std::unique_ptr<Impl> d;
  Provider provider_ = Provider::Anthropic;
};

}  // namespace orionx::ai
