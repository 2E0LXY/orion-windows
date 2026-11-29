// OrionX AI assistant core (Linux). Mirrors the Android OrionAssistant behaviour.
// Blocking calls: run run() / list_models() on a worker thread, never the GTK main thread.
#pragma once
#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

namespace orionx::ai {

enum class Provider { Anthropic, OpenAI, Gemini };
enum class Mode { Ask = 0, Block = 1, Allow = 2 };

const char* provider_id(Provider p);
const char* provider_name(Provider p);
const char* default_model(Provider p);
extern const std::vector<std::string> kToolNames;

// Implemented by the UI. perform/approve are called from the worker thread and may block.
struct Host {
  virtual ~Host() = default;
  virtual bool can_control() = 0;                       // false in private windows
  virtual std::string perform(const std::string& tool, const std::string& args_json) = 0;
  virtual bool approve(const std::string& tool, const std::string& detail) = 0;  // Allow once / Deny
  virtual Mode mode(const std::string& tool) = 0;
  virtual void on_text(const std::string& line) = 0;    // transcript line
};

constexpr int kMaxSteps = 10;

// Only these prefixes may be contacted. No redirects, 1 MB response cap.
bool url_allowed(const std::string& url);
// Returns model ids offered to this key; empty vector + error on failure.
std::vector<std::string> list_models(Provider p, const std::string& key, std::string* error);

class Assistant {
 public:
  explicit Assistant(Host* host) : host_(host) {}
  void stop() { stop_ = true; }
  bool running() const { return running_; }
  // Blocking agent loop.
  void run(Provider p, const std::string& model, const std::string& key, const std::string& task);
 private:
  std::string run_tool(const std::string& tool, const std::string& args_json);
  Host* host_;
  std::atomic<bool> stop_{false};
  std::atomic<bool> running_{false};
};

std::string scrub(const std::string& text, const std::string& key);

}  // namespace orionx::ai
